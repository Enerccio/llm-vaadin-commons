package com.github.enerccio.llm.commons.webhook;

import com.github.enerccio.llm.commons.domain.security.OutboundAddressGuard;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.model.impl.Webhook;
import com.github.enerccio.llm.commons.domain.model.impl.WebhookDelivery;
import com.github.enerccio.llm.commons.domain.security.model.ApiKey;
import com.github.enerccio.llm.commons.domain.security.model.ApiKeyKind;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.service.WebhookService;
import com.github.enerccio.llm.commons.domain.webhook.WebhookActor;
import com.github.enerccio.llm.commons.domain.webhook.WebhookDeliveryStatus;
import com.github.enerccio.llm.commons.domain.webhook.WebhookEventType;
import com.github.enerccio.llm.commons.domain.webhook.WebhookSender;
import com.github.enerccio.llm.commons.domain.webhook.WebhookWorker;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.TestWebhookEvents.Event;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The webhooks: a user's addresses get the events signed, a failed delivery is tried again with the same id, local addresses
 * need the permission, a call of the API is the event's actor, and a scheduled event comes at its hour once a day. A receiver
 * on this machine answers.
 */
class WebhookTest extends PlatformTestBase {

    @Autowired
    private WebhookService webhookService;

    @Autowired
    private WebhookWorker worker;

    @Autowired
    private WebhookSender sender;

    /** What the receiver got: the headers it looks at and the body. */
    record Received(Map<String, String> headers, String body) {
        JsonObject json() {
            return JsonParser.parseString(body).getAsJsonObject();
        }

        String type() {
            return json().get("type").getAsString();
        }
    }

    private HttpServer server;
    private final List<Received> received = new CopyOnWriteArrayList<>();
    private volatile int answer = 200;
    private ExecutorService handlers;
    // counted down when /held has a request, and when the held and endless answers may end
    private final CountDownLatch held = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);

    @Autowired
    private ApplicationContext context;

    @BeforeEach
    void receiver() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/hook", exchange -> {
            Map<String, String> headers = new HashMap<>();
            for (String name : List.of("Content-Type", "User-Agent", WebhookSender.header("Event"), WebhookSender.header("Delivery"),
                    WebhookSender.header("Timestamp"), WebhookSender.header("Signature"))) {
                headers.put(name, exchange.getRequestHeaders().getFirst(name));
            }
            received.add(new Received(headers, new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            exchange.sendResponseHeaders(answer, -1);
            exchange.close();
        });
        // answers 200 once the test lets it, at the latest when the test ends
        server.createContext("/held", exchange -> {
            exchange.getRequestBody().readAllBytes();
            held.countDown();
            try {
                release.await(20, TimeUnit.SECONDS);
                exchange.sendResponseHeaders(200, -1);
            } catch (Exception e) {
                // the caller is gone
            } finally {
                exchange.close();
            }
        });
        // the head of the answer at once, then a body that never ends
        server.createContext("/endless", exchange -> {
            exchange.getRequestBody().readAllBytes();
            try (OutputStream body = exchange.getResponseBody()) {
                exchange.sendResponseHeaders(200, 0);
                while (release.getCount() > 0) {
                    body.write('.');
                    body.flush();
                    Thread.sleep(50);
                }
            } catch (Exception e) {
                // the caller is gone
            }
        });
        handlers = Executors.newCachedThreadPool(task -> {
            Thread thread = new Thread(task, "test-receiver");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(handlers);
        server.start();
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop(0);
        handlers.shutdownNow();
    }

    private String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    private static void await(String what, java.util.function.BooleanSupplier done) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!done.getAsBoolean()) {
            assertThat(System.nanoTime()).as(what).isLessThan(end);
            Thread.sleep(20);
        }
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/hook?token=x";
    }

    /** A user who may have webhooks to addresses on this machine. */
    private User localUser() throws Exception {
        User user = login();
        setPermission(user, PermissionType.NOTIFICATIONS, true);
        updatePermission(user, PermissionType.NOTIFICATIONS, permission -> permission.setNotificationsAllowLocal(true));
        return user;
    }

    private WebhookService.Created hook(Set<String> events) throws Exception {
        return webhookService.create(uniqueName("hook"), url(), true, events, null);
    }

    private void happened(String what) throws Exception {
        JsonObject data = new JsonObject();
        data.addProperty("what", what);
        webhookService.publish(Event.HAPPENED, LocalDate.of(2026, 3, 1), data);
    }

    @Test
    void theEventsAreTheApplicationsAndPing() {
        assertThat(webhookService.eventTypes()).extracting(WebhookEventType::getCode).containsExactly("test.happened", "test.daily");
        assertThat(webhookService.eventType("ping")).isSameAs(WebhookEventType.PING);
        assertThat(webhookService.eventType("nothing")).isNull();
        assertThat(WebhookSender.header("Signature")).isEqualTo("X-Llmc-Signature");
    }

    @Test
    void theSignatureIsTheHmacOfTheTimestampAndTheBody() throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("s3cret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String expected = HexFormat.of().formatHex(mac.doFinal("1700000000.{\"a\":1}".getBytes(StandardCharsets.UTF_8)));
        assertThat(WebhookSender.sign("s3cret", 1700000000L, "{\"a\":1}")).isEqualTo("sha256=" + expected);
    }

    @Test
    void theTestIsSignedAndDelivered() throws Exception {
        User user = localUser();
        WebhookService.Created created = hook(Set.of());
        assertThat(created.secret()).hasSizeGreaterThan(40);

        WebhookDelivery delivery = webhookService.sendTest(created.webhook());

        assertThat(delivery.getStatus()).isEqualTo(WebhookDeliveryStatus.DELIVERED);
        assertThat(delivery.getStatusCode()).isEqualTo(200);
        assertThat(received).hasSize(1);
        Received ping = received.getFirst();
        JsonObject envelope = ping.json();
        assertThat(envelope.get("type").getAsString()).isEqualTo("ping");
        assertThat(envelope.get("version").getAsInt()).isEqualTo(1);
        assertThat(envelope.get("user").getAsString()).isEqualTo(user.getLogin());
        assertThat(envelope.has("day")).isFalse();
        assertThat(envelope.get("createdAt").getAsString()).endsWith("Z");
        assertThat(ping.headers().get("Content-Type")).isEqualTo("application/json");
        assertThat(ping.headers().get("User-Agent")).isEqualTo("llmc-webhooks");
        assertThat(ping.headers().get(WebhookSender.header("Event"))).isEqualTo("ping");
        assertThat(ping.headers().get(WebhookSender.header("Delivery"))).isEqualTo(envelope.get("id").getAsString());
        long timestamp = Long.parseLong(ping.headers().get(WebhookSender.header("Timestamp")));
        assertThat(ping.headers().get(WebhookSender.header("Signature")))
                .isEqualTo(WebhookSender.sign(created.secret(), timestamp, ping.body()));

        // the stored secret is encrypted and still signs; a new one replaces it
        String renewed = webhookService.newSecret(created.webhook());
        assertThat(renewed).isNotEqualTo(created.secret());
        webhookService.sendTest(created.webhook());
        Received second = received.get(1);
        assertThat(second.headers().get(WebhookSender.header("Signature"))).isEqualTo(WebhookSender.sign(renewed,
                Long.parseLong(second.headers().get(WebhookSender.header("Timestamp"))), second.body()));
        assertThat(webhookService.recentDeliveries(created.webhook(), 10)).hasSize(2);
    }

    /** A queued test is its caller's to send: the background sender takes it only when it was left waiting, and once. */
    @Test
    void aQueuedTestIsSentOnceByTheOneWhoQueuedIt() throws Exception {
        localUser();
        WebhookService.Created created = hook(Set.of());
        long queued = System.currentTimeMillis();
        long ping = webhookService.queueTest(created.webhook());
        assertThat(webhookService.findDelivery(ping).getNextAttempt())
                .isGreaterThanOrEqualTo(queued + WebhookService.TEST_WAIT_SECONDS * 1000L);
        assertThat(worker.deliverDue(System.currentTimeMillis() + 1000)).as("not the background sender's yet").isZero();
        assertThat(received).isEmpty();

        assertThat(webhookService.attempt(ping, System.currentTimeMillis()).getStatus()).isEqualTo(WebhookDeliveryStatus.DELIVERED);
        assertThat(received).hasSize(1);
        assertThat(worker.deliverDue(Long.MAX_VALUE)).isZero();
        assertThat(received).hasSize(1);

        // one nobody sent (its sender is gone) is sent by the background sender after the wait, once, with no retry
        answer = 500;
        long left = webhookService.queueTest(created.webhook());
        long later = System.currentTimeMillis() + WebhookService.TEST_WAIT_SECONDS * 1000L + 1000;
        assertThat(worker.deliverDue(later)).isEqualTo(1);
        assertThat(received).hasSize(2);
        WebhookDelivery given = webhookService.findDelivery(left);
        assertThat(given.getStatus()).isEqualTo(WebhookDeliveryStatus.FAILED);
        assertThat(given.getNextAttempt()).isNull();
        assertThat(worker.deliverDue(Long.MAX_VALUE)).isZero();
    }

    @Test
    void anEventGoesOnlyToTheWebhooksThatWantIt() throws Exception {
        localUser();
        hook(Set.of("test.happened"));
        hook(Set.of("test.daily"));
        assertThatThrownBy(() -> hook(Set.of("no.such.event"))).isInstanceOf(IllegalArgumentException.class);

        happened("one");
        assertThat(worker.deliverDue(System.currentTimeMillis() + 1000)).isEqualTo(1);
        assertThat(received).singleElement().satisfies(r -> {
            assertThat(r.type()).isEqualTo("test.happened");
            assertThat(r.json().get("day").getAsString()).isEqualTo("2026-03-01");
            assertThat(r.json().getAsJsonObject("data").get("what").getAsString()).isEqualTo("one");
            assertThat(r.json().has("actor")).isFalse();
        });
    }

    @Test
    void aCallOfTheApiIsTheActorOfItsEvents() throws Exception {
        User user = localUser();
        hook(Set.of("test.happened"));
        ApiKey key = new ApiKey();
        key.setUuid("0b4f4f56-0000-4000-8000-00000000a001");
        key.setName("Assistant");
        key.setKind(ApiKeyKind.KEY);
        ApiKeyService.Principal principal = new ApiKeyService.Principal(key, user, Set.of(ApiScope.READ, ApiScope.WRITE));

        try (WebhookActor.Scope _ = WebhookActor.enter(principal)) {
            happened("by the key");
        }
        assertThat(WebhookActor.current()).isNull();

        worker.deliverDue(System.currentTimeMillis() + 1000);
        JsonObject actor = received.getFirst().json().getAsJsonObject("actor");
        assertThat(actor.get("key").getAsString()).isEqualTo("0b4f4f56-0000-4000-8000-00000000a001");
        assertThat(actor.get("name").getAsString()).isEqualTo("Assistant");
        assertThat(actor.get("kind").getAsString()).isEqualTo("key");
    }

    @Test
    void localAddressesNeedThePermission() throws Exception {
        User user = login();
        assertThat(webhookService.mayUse(user)).isFalse();
        assertThatThrownBy(() -> hook(Set.of())).isInstanceOf(SecurityException.class);

        setPermission(user, PermissionType.NOTIFICATIONS, true);
        assertThat(webhookService.mayUse(user)).isTrue();
        assertThat(webhookService.checkUrl(url())).isEqualTo(WebhookSender.ONLY_PUBLIC);
        assertThat(webhookService.checkUrl("http://169.254.169.254/latest")).isEqualTo(WebhookSender.ONLY_PUBLIC);
        assertThat(webhookService.checkUrl("ftp://example.com/x")).isNotNull();
        assertThatThrownBy(() -> hook(Set.of())).isInstanceOf(IllegalArgumentException.class)
                .hasMessage(WebhookSender.ONLY_PUBLIC);

        updatePermission(user, PermissionType.NOTIFICATIONS, permission -> permission.setNotificationsAllowLocal(true));
        WebhookService.Created created = hook(Set.of("test.happened"));

        // the permission for local addresses taken back: refused when it is called
        updatePermission(user, PermissionType.NOTIFICATIONS, permission -> permission.setNotificationsAllowLocal(false));
        WebhookDelivery delivery = webhookService.sendTest(created.webhook());
        assertThat(delivery.getStatus()).isEqualTo(WebhookDeliveryStatus.FAILED);
        assertThat(delivery.getError()).isEqualTo(WebhookSender.ONLY_PUBLIC);

        // no permission at all: an event waiting is given up, nothing reaches the address
        updatePermission(user, PermissionType.NOTIFICATIONS, permission -> permission.setNotificationsAllowLocal(true));
        happened("waiting");
        setPermission(user, PermissionType.NOTIFICATIONS, false);
        assertThatThrownBy(() -> webhookService.sendTest(created.webhook())).isInstanceOf(SecurityException.class);
        assertThat(worker.deliverDue(System.currentTimeMillis() + 1000)).isEqualTo(1);
        WebhookDelivery given = webhookService.recentDeliveries(created.webhook(), 1).getFirst();
        assertThat(given.getType()).isEqualTo("test.happened");
        assertThat(given.getStatus()).isEqualTo(WebhookDeliveryStatus.FAILED);
        assertThat(given.getAttempts()).isZero();
        assertThat(received).isEmpty();
    }

    /** The host of an address is looked up before the transaction that saves the webhook: no writer waits for the network. */
    @Test
    void theAddressIsLookedUpOutsideTheTransactionThatSavesIt() throws Exception {
        User user = login();
        setPermission(user, PermissionType.NOTIFICATIONS, true);
        List<Boolean> inTransaction = new CopyOnWriteArrayList<>();
        sender.setAddressGuard(new OutboundAddressGuard(host -> {
            inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return new InetAddress[] {InetAddress.getByAddress(host, new byte[] {93, (byte) 184, (byte) 216, 34})};
        }, OutboundAddressGuard::isPrivate));
        try {
            WebhookService.Created created = webhookService.create(uniqueName("hook"), "https://hooks.example/in", true, Set.of(), null);
            assertThat(inTransaction).isNotEmpty().containsOnly(false);
            inTransaction.clear();
            Webhook changed = webhookService.update(created.webhook(), "renamed", "https://other.example/in", false, Set.of(), null);
            assertThat(inTransaction).isNotEmpty().containsOnly(false);
            assertThat(changed.getName()).isEqualTo("renamed");
            assertThat(changed.getUrl()).isEqualTo("https://other.example/in");
            inTransaction.clear();
            assertThat(webhookService.checkUrl("https://third.example/in")).isNull();
            assertThat(inTransaction).containsOnly(false);

            // what is wrong is said before anything is saved, and a failure inside saves nothing
            assertThatThrownBy(() -> webhookService.create(" ", "https://hooks.example/in", true, Set.of(), null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> webhookService.create(uniqueName("hook"), "https://hooks.example/in", true, Set.of("no.such.event"), null))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Unknown event");
            assertThat(webhookService.findAllForUser()).hasSize(1);
        } finally {
            sender.setAddressGuard(null);
        }
    }

    /** An attempt ends with the attempt's time, whatever the receiver does after the head of its answer. */
    @Test
    void aReceiverThatNeverEndsItsAnswerIsAFailedAttempt() {
        WebhookSender impatient = new WebhookSender();
        impatient.setAttemptTimeout(Duration.ofMillis(700));
        long start = System.nanoTime();
        WebhookSender.Answer got = impatient.send(new WebhookService.Outgoing(1, url("/endless"), "secret",
                "0b4f4f56-0000-4000-8000-00000000e001", "ping", "{}", true), 1700000000L);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(8));
        assertThat(got.delivered()).isFalse();
        assertThat(got.interrupted()).isFalse();
        assertThat(got.status()).isNull();
        assertThat(got.error()).contains("did not finish").contains("700 milliseconds");
        assertThatThrownBy(() -> impatient.setAttemptTimeout(Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
    }

    /** A user's receiver that does not answer holds up that user's deliveries only, and waking the sender often costs nothing. */
    @Test
    void aSlowReceiverOfOneUserDoesNotHoldTheOthers() throws Exception {
        localUser();
        WebhookService.Created slow = webhookService.create(uniqueName("slow"), url("/held"), true, Set.of("test.happened"), null);
        happened("held");
        happened("held too");
        User other = localUser();
        WebhookService.Created quick = hook(Set.of("test.happened"));
        happened("quick");

        WebhookWorker started = new WebhookWorker();
        context.getAutowireCapableBeanFactory().autowireBean(started);
        started.afterPropertiesSet();
        try {
            for (int i = 0; i < 1000; i++) {
                started.wake();
            }
            assertThat(held.await(10, TimeUnit.SECONDS)).as("the slow receiver is called").isTrue();
            await("the other user's event arrives meanwhile", () -> !received.isEmpty());
            assertThat(received.getFirst().json().get("user").getAsString()).isEqualTo(other.getLogin());
            await("it is stored as delivered", () -> {
                try {
                    return webhookService.recentDeliveries(quick.webhook(), 1).getFirst().getStatus() == WebhookDeliveryStatus.DELIVERED;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });

            // a later event of the other user goes out too, the slow one still not answering
            happened("quick again");
            started.wake();
            await("the next event arrives", () -> received.size() == 2);

            release.countDown();
            loginAs(slow.webhook().getOwner());
            await("the held deliveries end, one after the other", () -> {
                try {
                    return webhookService.recentDeliveries(slow.webhook(), 10).stream()
                            .allMatch(delivery -> delivery.getStatus() == WebhookDeliveryStatus.DELIVERED);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            assertThat(webhookService.recentDeliveries(slow.webhook(), 10)).hasSize(2);
        } finally {
            started.destroy();
        }
    }

    /** A call cut off by an interrupt (the server stops) is no attempt: the delivery waits as it did and is sent later. */
    @Test
    void anAttemptCutOffByAnInterruptIsNotCounted() throws Exception {
        localUser();
        WebhookService.Created created = webhookService.create(uniqueName("held"), url("/held"), true, Set.of("test.happened"), null);
        happened("cut off");
        WebhookDelivery waiting = webhookService.recentDeliveries(created.webhook(), 1).getFirst();

        Thread sending = new Thread(() -> {
            try {
                webhookService.attempt(waiting.getId(), System.currentTimeMillis());
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }, "test-attempt");
        sending.start();
        assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
        sending.interrupt();
        sending.join(10_000);
        assertThat(sending.isAlive()).isFalse();

        WebhookDelivery after = webhookService.findDelivery(waiting.getId());
        assertThat(after.getStatus()).isEqualTo(WebhookDeliveryStatus.PENDING);
        assertThat(after.getAttempts()).isZero();
        assertThat(after.getError()).isNull();
        assertThat(after.getNextAttempt()).isEqualTo(waiting.getNextAttempt());

        release.countDown();
        assertThat(worker.deliverDue(System.currentTimeMillis() + 1000)).isEqualTo(1);
        WebhookDelivery sent = webhookService.findDelivery(waiting.getId());
        assertThat(sent.getStatus()).isEqualTo(WebhookDeliveryStatus.DELIVERED);
        assertThat(sent.getAttempts()).isEqualTo(1);
    }

    @Test
    void aFailedDeliveryIsTriedAgainWithTheSameIdThenGivenUp() throws Exception {
        localUser();
        hook(Set.of("test.happened"));
        answer = 500;
        happened("failing");

        long now = System.currentTimeMillis() + 1000;
        assertThat(worker.deliverDue(now)).isEqualTo(1);
        WebhookDelivery delivery = webhookService.findDue(Long.MAX_VALUE, 10).getFirst();
        assertThat(delivery.getStatus()).isEqualTo(WebhookDeliveryStatus.PENDING);
        assertThat(delivery.getAttempts()).isEqualTo(1);
        assertThat(delivery.getStatusCode()).isEqualTo(500);
        assertThat(delivery.getNextAttempt()).isEqualTo(now + 60_000);

        // not before its time
        assertThat(worker.deliverDue(now + 59_000)).isZero();
        long at = now;
        for (int minutes : WebhookService.RETRY_MINUTES) {
            at += minutes * 60_000L;
            assertThat(worker.deliverDue(at)).isEqualTo(1);
        }
        WebhookDelivery last = webhookService.findDelivery(delivery.getId());
        assertThat(last.getStatus()).isEqualTo(WebhookDeliveryStatus.FAILED);
        assertThat(last.getAttempts()).isEqualTo(1 + WebhookService.RETRY_MINUTES.length);
        assertThat(received).hasSize(6);
        assertThat(received.stream().map(r -> r.headers().get(WebhookSender.header("Delivery"))).distinct()).hasSize(1);
        assertThat(worker.deliverDue(Long.MAX_VALUE)).isZero();

        // a receiver back up gets the next one at once
        answer = 204;
        happened("working");
        assertThat(worker.deliverDue(System.currentTimeMillis() + 1000)).isEqualTo(1);
        assertThat(received).hasSize(7);
    }

    @Test
    void aScheduledEventComesAtItsHourOnceADay() throws Exception {
        localUser();
        WebhookService.Created atNine = hook(Set.of("test.daily"));
        WebhookService.Created atSix = webhookService.create(uniqueName("hook"), url(), true, Set.of("test.daily"),
                Map.of("test.daily", 6));
        assertThat(atNine.webhook().getHour(Event.DAILY)).isEqualTo(9);
        assertThat(atSix.webhook().getHour(Event.DAILY)).isEqualTo(6);

        LocalDate day = LocalDate.of(2026, 3, 5);
        worker.runScheduled(day.atTime(5, 0));
        worker.runScheduled(day.atTime(7, 0));
        worker.deliverDue(Long.MAX_VALUE);
        assertThat(received).hasSize(1);
        worker.runScheduled(day.atTime(10, 0));
        worker.runScheduled(day.atTime(23, 0));
        worker.deliverDue(Long.MAX_VALUE);
        assertThat(received).hasSize(2).allSatisfy(r -> assertThat(r.type()).isEqualTo("test.daily"));
        // the next day again
        worker.runScheduled(day.plusDays(1).atTime(12, 0));
        worker.deliverDue(Long.MAX_VALUE);
        assertThat(received).hasSize(4);

        // an hour set back to the default
        Webhook changed = webhookService.update(atSix.webhook(), atSix.webhook().getName(), url(), true, Set.of("test.daily"),
                new HashMap<>());
        assertThat(changed.getHour(Event.DAILY)).isEqualTo(9);
        assertThat(changed.getSentFor(Event.DAILY)).isEqualTo(day.plusDays(1).toString());
    }

    @Test
    void theWorkerRunsTheScheduledEventsAsEachOwner() throws Exception {
        User first = localUser();
        hook(Set.of("test.daily"));
        User second = localUser();
        hook(Set.of("test.daily"));
        worker.runScheduled(LocalDateTime.of(2026, 3, 6, 12, 0));
        worker.deliverDue(Long.MAX_VALUE);
        assertThat(received).extracting(r -> r.json().get("user").getAsString()).contains(first.getLogin(), second.getLogin());
    }
}
