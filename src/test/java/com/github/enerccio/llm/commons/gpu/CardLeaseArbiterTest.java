package com.github.enerccio.llm.commons.gpu;

import com.github.enerccio.llm.commons.domain.service.GpuService;
import com.github.enerccio.llm.commons.domain.service.gpu.*;
import com.github.enerccio.llm.commons.domain.service.gpu.GpuArbiter.LockDef;
import com.github.enerccio.llm.commons.domain.service.gpu.GpuStepRunner.Step;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The turns on a GPU with a card arbiter (gpu-control's lease), without a server: the arbiter is a fake that writes what it is asked into the
 * same log as the steps, and the test plays the other program (asks for the card back, closes the connection).
 */
class CardLeaseArbiterTest {

    private static final CardArbiterEndpoint ARBITER = new CardArbiterEndpoint("ws://gpu-control:8000", "secret", "test-app");

    private final List<String> log = new CopyOnWriteArrayList<>();
    private final Map<String, LockDef> locks = new ConcurrentHashMap<>();
    private final FakeClient client = new FakeClient();

    private final GpuArbiter.StepRunner runner = new GpuArbiter.StepRunner() {
        @Override
        public void runAll(List<Step> steps) {
            steps.forEach(step -> log.add(step.name()));
        }

        @Override
        public String runAllRegardless(List<Step> steps) {
            steps.forEach(step -> log.add(step.name()));
            return null;
        }
    };

    private final GpuArbiter arbiter = new GpuArbiter(uuid -> uuid == null ? null : locks.get(uuid), runner, client);

    /** The arbiter of the card as the test drives it: grants at once unless told to wait or fail. */
    private final class FakeClient implements CardLeaseClient {
        volatile FakeConnection connection;
        volatile int connects;
        volatile CountDownLatch grantGate;
        volatile String failWith;
        volatile String connectFailsWith;

        @Override
        public Connection connect(CardArbiterEndpoint endpoint, Listener listener) throws GpuException {
            if (connectFailsWith != null) {
                throw new GpuException(connectFailsWith);
            }
            connects++;
            log.add("connect " + endpoint.owner());
            connection = new FakeConnection(endpoint, listener);
            return connection;
        }
    }

    private final class FakeConnection implements CardLeaseClient.Connection {
        final CardArbiterEndpoint endpoint;
        final CardLeaseClient.Listener listener;
        volatile boolean open = true;

        FakeConnection(CardArbiterEndpoint endpoint, CardLeaseClient.Listener listener) {
            this.endpoint = endpoint;
            this.listener = listener;
        }

        @Override
        public CardArbiterEndpoint endpoint() {
            return endpoint;
        }

        @Override
        public void acquire(String lockName, CardNeed need, BooleanSupplier cancelled) throws GpuException {
            log.add("card " + need.models() + need.containers());
            CountDownLatch gate = client.grantGate;
            if (gate != null) {
                listener.waiting(this, 1, "joi");
                while (true) {
                    try {
                        if (gate.await(50, TimeUnit.MILLISECONDS)) {
                            break;
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw GpuException.cancelled();
                    }
                    if (cancelled.getAsBoolean()) {
                        log.add("card cancelled");
                        throw GpuException.cancelled();
                    }
                    if (!open) {
                        throw new GpuException("closed");
                    }
                }
            }
            if (client.failWith != null) {
                throw new GpuException(client.failWith);
            }
        }

        @Override
        public void release() {
            log.add("card back");
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() {
            open = false;
            log.add("close");
        }

        /** The other program waits for the card. */
        void askBack() {
            listener.releaseRequested(this, "joi");
        }

        /** The arbiter went away. */
        void drop() {
            open = false;
            listener.closed(this);
        }
    }

    private static Step step(String name) {
        return new Step(name, "http://localhost/", "POST", null, null, 1, 0);
    }

    private void cardLock(String uuid, String gpu, String models, String containers) {
        locks.put(uuid, new LockDef(uuid, uuid, gpu, 0, List.of(step("load " + uuid)), List.of(step("free " + uuid)), false, List.of(),
                ARBITER, CardNeed.parse(models, containers)));
    }

    private static GpuLease get(CompletableFuture<GpuLease> future) throws Exception {
        return future.get(10, TimeUnit.SECONDS);
    }

    private void awaitLog(String entry) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!log.contains(entry) && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertThat(log).contains(entry);
    }

    private void awaitIdle(String gpu) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (arbiter.status(gpu).switching() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
    }

    @Test
    void aSwitchTakesTheCardWithTheNeedOfTheJobThenRunsTheAcquireSteps() throws Exception {
        cardLock("llm", "gpu", "{{model | strip:openai/}}, embed", "");
        get(arbiter.acquireAsync("llm", GpuService.textModel("openai/big-32b"), null)).close();
        get(arbiter.acquireAsync("llm", GpuService.textModel("openai/big-32b"), null)).close();

        assertThat(log).containsExactly("connect test-app", "card [big-32b, embed][]", "load llm");
        assertThat(arbiter.loadedLock("gpu")).isEqualTo("llm");
    }

    @Test
    void aJobOfTheSameLockThatNeedsAnotherModelTakesTheCardAgain() throws Exception {
        cardLock("llm", "gpu", "{{model}}", "");
        get(arbiter.acquireAsync("llm", GpuService.model("big"), null)).close();
        get(arbiter.acquireAsync("llm", GpuService.model("small"), null)).close();

        assertThat(log).containsExactly("connect test-app", "card [big][]", "load llm", "free llm", "card back", "card [small][]", "load llm");
        assertThat(client.connects).as("one connection for both").isEqualTo(1);
    }

    @Test
    void anIdleHolderGivesTheCardBackWhenAskedAndTheNextJobTakesItAgain() throws Exception {
        cardLock("llm", "gpu", "big", "");
        get(arbiter.acquireAsync("llm", null)).close();
        client.connection.askBack();
        awaitLog("card back");
        awaitIdle("gpu");
        assertThat(arbiter.loadedLock("gpu")).as("the card is someone else's now").isNull();

        get(arbiter.acquireAsync("llm", null)).close();
        assertThat(log).containsExactly("connect test-app", "card [big][]", "load llm", "free llm", "card back", "card [big][]", "load llm");
    }

    @Test
    void whenAskedTheRunningJobsFinishAndNoNewOneStartsOnTheOldGrant() throws Exception {
        cardLock("llm", "gpu", "big", "");
        GpuLease running = get(arbiter.acquireAsync("llm", null));
        client.connection.askBack();
        CompletableFuture<GpuLease> next = arbiter.acquireAsync("llm", null);
        Thread.sleep(100);
        assertThat(next).as("waits for the running job and a new grant").isNotDone();
        assertThat(log).doesNotContain("card back");

        running.close();
        get(next).close();
        assertThat(log).containsExactly("connect test-app", "card [big][]", "load llm", "free llm", "card back", "card [big][]", "load llm");
    }

    @Test
    void aClosedConnectionIsNotTrustedTheNextJobConnectsAgain() throws Exception {
        cardLock("llm", "gpu", "big", "");
        get(arbiter.acquireAsync("llm", null)).close();
        client.connection.drop();
        awaitIdle("gpu");
        get(arbiter.acquireAsync("llm", null)).close();

        assertThat(log).containsExactly("connect test-app", "card [big][]", "load llm", "free llm", "connect test-app", "card [big][]", "load llm");
    }

    @Test
    void aFailedSwitchOfTheCardFailsTheJobAndTheNextTriesAgain() throws Exception {
        cardLock("llm", "gpu", "big", "");
        client.failWith = "big did not load";
        assertThatThrownBy(() -> get(arbiter.acquireAsync("llm", null))).hasCauseInstanceOf(GpuException.class)
                .hasMessageContaining("big did not load");
        assertThat(log).doesNotContain("load llm");
        assertThat(arbiter.loadedLock("gpu")).isNull();
        assertThat(log).as("the place the arbiter may still keep is given back").containsExactly("connect test-app", "card [big][]", "card back");

        client.failWith = null;
        get(arbiter.acquireAsync("llm", null)).close();
        assertThat(arbiter.loadedLock("gpu")).isEqualTo("llm");
    }

    @Test
    void anUnreachableArbiterFailsTheJob() {
        cardLock("llm", "gpu", "big", "");
        client.connectFailsWith = "The card arbiter at ws://gpu-control:8000/gpu/lease can't be reached";
        assertThatThrownBy(() -> get(arbiter.acquireAsync("llm", null))).hasMessageContaining("can't be reached");
        assertThat(arbiter.status("gpu").switching()).isFalse();
    }

    @Test
    void aJobWaitingForTheCardCanBeCancelledAndTheStatusNamesTheHolder() throws Exception {
        cardLock("llm", "gpu", "big", "");
        client.grantGate = new CountDownLatch(1);
        CompletableFuture<GpuLease> waiting = arbiter.acquireAsync("llm", null);
        awaitLog("card [big][]");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (arbiter.status("gpu").cardHolder() == null && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertThat(arbiter.status("gpu").cardHolder()).isEqualTo("joi");

        waiting.cancel(true);
        awaitLog("card cancelled");
        awaitIdle("gpu");
        assertThat(arbiter.status("gpu").cardHolder()).isNull();
        assertThat(log).doesNotContain("load llm");

        client.grantGate = null;
        get(arbiter.acquireAsync("llm", null)).close();
        assertThat(arbiter.loadedLock("gpu")).isEqualTo("llm");
    }

    @Test
    void switchingToALockWithoutTheArbiterGivesTheCardBack() throws Exception {
        cardLock("llm", "gpu", "big", "");
        locks.put("plain", new LockDef("plain", "plain", "gpu", 0, List.of(step("load plain")), List.of(step("free plain"))));
        get(arbiter.acquireAsync("llm", null)).close();
        get(arbiter.acquireAsync("plain", null)).close();

        assertThat(log).containsExactly("connect test-app", "card [big][]", "load llm", "free llm", "card back", "load plain", "close");
        assertThat(client.connection.isOpen()).as("a GPU without a card arbiter keeps no connection to one").isFalse();
    }

    @Test
    void aGpuThatLostItsArbiterGivesTheCardBackAndClosesTheConnection() throws Exception {
        cardLock("llm", "gpu", "big", "");
        get(arbiter.acquireAsync("llm", null)).close();

        arbiter.cardArbiterIs("gpu", ARBITER);
        assertThat(client.connection.isOpen()).as("the same arbiter: nothing changes").isTrue();

        // the GPU was deleted, or its definition names no arbiter any more
        locks.clear();
        arbiter.cardArbiterIs("gpu", null);
        awaitLog("close");

        assertThat(log).containsExactly("connect test-app", "card [big][]", "load llm", "free llm", "card back", "close");
        assertThat(arbiter.loadedLock("gpu")).isNull();
    }

    @Test
    void theConnectionOfALostArbiterIsClosedOnlyAfterTheRunningJobs() throws Exception {
        cardLock("llm", "gpu", "big", "");
        GpuLease running = get(arbiter.acquireAsync("llm", null));

        arbiter.cardArbiterIs("gpu", null);
        assertThat(client.connection.isOpen()).as("a job works on the card").isTrue();
        assertThat(log).doesNotContain("card back");

        running.close();
        awaitLog("close");
        assertThat(log).containsExactly("connect test-app", "card [big][]", "load llm", "free llm", "card back", "close");
    }

    @Test
    void aConnectionThatHoldsNothingIsClosedAtOnceWhenTheArbiterIsGone() throws Exception {
        cardLock("llm", "gpu", "big", "");
        get(arbiter.acquireAsync("llm", null)).close();
        assertThat(arbiter.unload("gpu").get(10, TimeUnit.SECONDS)).isNull();

        arbiter.cardArbiterIs("gpu", new CardArbiterEndpoint("ws://another:8000", "secret", "test-app"));

        assertThat(client.connection.isOpen()).isFalse();
    }

    @Test
    void anUnloadGivesTheCardBack() throws Exception {
        cardLock("llm", "gpu", "big", "chatterbox");
        get(arbiter.acquireAsync("llm", null)).close();
        assertThat(arbiter.unload("gpu").get(10, TimeUnit.SECONDS)).isNull();
        assertThat(log).containsExactly("connect test-app", "card [big][chatterbox]", "load llm", "free llm", "card back");
    }

    @Test
    void theNeedIsCleanedAndFilled() {
        CardNeed need = CardNeed.parse(" b , a\n{{model | strip:openai/}},a,, ", "chatterbox");
        assertThat(need.models()).containsExactly("a", "b", "{{model | strip:openai/}}");
        assertThat(need.with(Map.of("model", "openai/big")).models()).containsExactly("a", "b", "big");
        assertThat(need.with(Map.of()).models()).as("an empty variable drops the name").containsExactly("a", "b");
        assertThat(CardNeed.parse(null, " ").isEmpty()).isTrue();
    }

    @Test
    void theAddressOfTheLease() {
        assertThat(new CardArbiterEndpoint("http://gpu-control:8000", null, "x").leaseUri()).hasToString("ws://gpu-control:8000/gpu/lease");
        assertThat(new CardArbiterEndpoint("https://gpu.example/", null, "x").leaseUri()).hasToString("wss://gpu.example/gpu/lease");
        assertThat(new CardArbiterEndpoint("wss://gpu.example/proxy/lease?a=1", null, "x").leaseUri())
                .hasToString("wss://gpu.example/proxy/lease?a=1");
        assertThatThrownBy(() -> new CardArbiterEndpoint("ftp://x", null, "x").leaseUri()).isInstanceOf(IllegalArgumentException.class);
        assertThat(new CardArbiterEndpoint("ws://x", "secret", "app").toString()).doesNotContain("secret");
    }
}
