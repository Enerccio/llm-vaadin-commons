package com.github.enerccio.llm.commons.inference;

import com.github.enerccio.llm.commons.domain.components.AILimit;
import com.github.enerccio.llm.commons.domain.collections.LimitStrategy;
import com.github.enerccio.llm.commons.domain.collections.ResetStrategy;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.Gpu;
import com.github.enerccio.llm.commons.domain.model.impl.GpuLock;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.domain.model.impl.Usage;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.AIGate;
import com.github.enerccio.llm.commons.domain.service.AILimitService;
import com.github.enerccio.llm.commons.domain.service.CancellationToken;
import com.github.enerccio.llm.commons.domain.service.GpuService;
import com.github.enerccio.llm.commons.domain.service.InferenceException;
import com.github.enerccio.llm.commons.domain.service.InferenceService;
import com.github.enerccio.llm.commons.domain.service.InferenceService.ChunkType;
import com.github.enerccio.llm.commons.domain.service.InferenceService.InferenceAsyncCallback;
import com.github.enerccio.llm.commons.domain.service.InferenceService.InferenceAsyncController;
import com.github.enerccio.llm.commons.domain.service.UsageService;
import com.github.enerccio.llm.commons.domain.service.gpu.GpuStatus;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import com.github.enerccio.llm.commons.domain.service.inference.LLMRole;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The paths of a request that do not end with an answer ({@code OpenAICompatibleInferenceService}, {@code GatedInferenceService},
 * {@code ObservedInferenceService}): a server error is retried as often as the AI says, a refused request is not, a stream
 * cut in the middle keeps what came, and a stopped or failed request gives back its connection, its GPU lock and its
 * hold on the token limit.
 */
class InferenceFailurePathsTest extends PlatformTestBase {

    private static final List<LLMChatMessage> PAYLOAD = List.of(LLMChatMessage.of(LLMRole.USER, "Write."));

    @Autowired
    private AIGate gate;

    @Autowired
    private GpuService gpuService;

    @Autowired
    private AILimitService limitService;

    @Autowired
    private UsageService usageService;

    /** What a stream did. */
    private static class Stream implements InferenceAsyncCallback {
        final StringBuilder text = new StringBuilder();
        final CompletableFuture<String> done = new CompletableFuture<>();
        final CountDownLatch firstChunk = new CountDownLatch(1);
        volatile boolean cancelled;

        @Override
        public void onChunk(InferenceAsyncController controller, ChunkType chunkType, String chunk) {
            if (chunkType == ChunkType.RESPONSE) {
                text.append(chunk);
            }
            firstChunk.countDown();
            // the stream is pulled: the next chunk comes when the callback asks for it
            controller.continueInference();
        }

        @Override
        public void onCompletion() {
            done.complete(text.toString());
        }

        @Override
        public void onCancel() {
            cancelled = true;
            done.cancel(false);
        }

        @Override
        public void onError(Throwable exception) {
            done.completeExceptionally(exception);
        }

        @Override
        public boolean isDead() {
            return false;
        }
    }

    private OpenAICompatible ai(Integer maxRetries) throws Exception {
        OpenAICompatible ai = createAI();
        ai.setMaxRetries(maxRetries);
        return (OpenAICompatible) aiService.save(ai);
    }

    private InferenceService service(AI ai) throws Exception {
        return inferenceServices.forAI(ai);
    }

    /** The error a stream ended with. */
    private static InferenceException failure(Stream stream) throws Exception {
        try {
            stream.done.get(30, TimeUnit.SECONDS);
        } catch (ExecutionException e) {
            assertThat(e.getCause()).isInstanceOf(InferenceException.class);
            return (InferenceException) e.getCause();
        }
        throw new AssertionError("the stream did not fail: " + stream.text);
    }

    private static void waitUntil(java.util.function.BooleanSupplier condition) throws InterruptedException {
        for (int i = 0; i < 200 && !condition.getAsBoolean(); i++) {
            Thread.sleep(25);
        }
    }

    @Test
    void aServerErrorIsRetried() throws Exception {
        login();
        OpenAICompatible ai = ai(1);
        llm.enqueue(MockLLMResponse.error(503, "busy"), MockLLMResponse.text("after the retry"));
        Stream stream = new Stream();

        service(ai).stream(PAYLOAD, stream);

        assertThat(stream.done.get(30, TimeUnit.SECONDS)).isEqualTo("after the retry");
        assertThat(llm.getCompletionRequests()).hasSize(2);
    }

    @Test
    void theRetriesEndWhereTheAiSays() throws Exception {
        login();
        OpenAICompatible ai = ai(0);
        llm.enqueue(MockLLMResponse.error(500, "broken"), MockLLMResponse.text("never asked"));
        Stream stream = new Stream();

        service(ai).stream(PAYLOAD, stream);

        assertThat(failure(stream)).satisfies(e -> {
            assertThat(e.getType()).isEqualTo(InferenceException.Type.SERVER);
            assertThat(e.getStatusCode()).isEqualTo(500);
        });
        assertThat(llm.getCompletionRequests()).hasSize(1);
        waitUntil(() -> gate.active(ai) == 0);
        assertThat(gate.active(ai)).as("the connection is given back").isZero();
    }

    @Test
    void aRefusedRequestIsNotRetried() throws Exception {
        login();
        OpenAICompatible ai = ai(2);
        llm.enqueue(MockLLMResponse.error(400, "bad request"), MockLLMResponse.text("never asked"));
        Stream stream = new Stream();

        service(ai).stream(PAYLOAD, stream);

        assertThat(failure(stream)).satisfies(e -> {
            assertThat(e.getType()).isEqualTo(InferenceException.Type.BAD_REQUEST);
            assertThat(e.getStatusCode()).isEqualTo(400);
        });
        assertThat(llm.getCompletionRequests()).hasSize(1);
    }

    /** A stream that stops before its end (no finish reason, no {@code [DONE]}) keeps the text that came: the caller keeps it. */
    @Test
    void aStreamCutInTheMiddleKeepsWhatCameAndGivesTheConnectionBack() throws Exception {
        login();
        OpenAICompatible ai = ai(0);
        llm.enqueue(MockLLMResponse.chunks("one ", "two ", "three ", "four").disconnectAfter(2));
        Stream stream = new Stream();

        service(ai).stream(PAYLOAD, stream);

        assertThat(stream.done.get(30, TimeUnit.SECONDS)).isEqualTo("one two ");
        waitUntil(() -> gate.active(ai) == 0);
        assertThat(gate.active(ai)).isZero();
    }

    @Test
    void aStoppedStreamGivesBackItsConnectionAndItsGpuLock() throws Exception {
        loginAdmin();
        Gpu gpu = new Gpu();
        gpu.setName(uniqueName("gpu"));
        gpu = gpuService.saveGpu(gpu);
        GpuLock lock = new GpuLock();
        lock.setName("llm");
        lock.setGpu(gpu);
        lock = gpuService.saveLock(lock);
        OpenAICompatible ai = createAI();
        ai.setGpuLock(lock.getUuid());
        ai = (OpenAICompatible) aiService.save(ai);
        String gpuUuid = gpu.getUuid();
        llm.enqueue(MockLLMResponse.split("a long answer that streams slowly, word by word", 3).chunkDelay(Duration.ofMillis(100)));
        Stream stream = new Stream();

        CancellationToken token = service(ai).stream(PAYLOAD, stream);
        assertThat(stream.firstChunk.await(10, TimeUnit.SECONDS)).isTrue();
        assertThat(active(gpuUuid)).as("the GPU is held while it streams").isEqualTo(1);
        token.cancel();

        OpenAICompatible held = ai;
        waitUntil(() -> stream.cancelled && gate.active(held) == 0 && active(gpuUuid) == 0);
        assertThat(stream.cancelled).isTrue();
        assertThat(gate.active(ai)).isZero();
        assertThat(active(gpuUuid)).isZero();
    }

    private int active(String gpuUuid) {
        try {
            return gpuService.statuses().stream().filter(s -> s.gpuUuid().equals(gpuUuid)).mapToInt(GpuStatus::active).sum();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void aFailedOrStoppedRequestGivesItsHoldOnTheLimitBack() throws Exception {
        User admin = loginAdmin();
        OpenAICompatible shared = createAI();
        shared.setShared(true);
        shared.setMaxRetries(0);
        shared = (OpenAICompatible) aiService.save(shared);
        User reader = createUser();
        AILimit limit = new AILimit();
        limit.setStrategy(LimitStrategy.TOKEN_LIMIT);
        limit.setResetStrategy(ResetStrategy.DAILY);
        limit.setTotalTokens(100_000L);
        limitService.setLimit(shared, reader, limit);
        loginAs(reader);

        llm.enqueue(MockLLMResponse.error(500, "broken"));
        Stream failed = new Stream();
        service(shared).stream(PAYLOAD, failed);
        assertThatThrownBy(() -> failed.done.get(30, TimeUnit.SECONDS)).isNotNull();

        llm.enqueue(MockLLMResponse.split("slowly streamed text", 2).chunkDelay(Duration.ofMillis(100)));
        Stream stopped = new Stream();
        CancellationToken token = service(shared).stream(PAYLOAD, stopped);
        assertThat(stopped.firstChunk.await(10, TimeUnit.SECONDS)).isTrue();
        token.cancel();
        waitUntil(() -> stopped.cancelled);
        Thread.sleep(200);

        // what is left of the limit can be held whole: neither request still holds a part of it
        Usage usage = usageService.findForUser(shared);
        long used = usage == null ? 0 : usage.getPeriodPrefillTokens() + usage.getPeriodGeneratedTokens();
        AILimitService.Hold all = limitService.hold(shared, 100_000L - used, 0);
        all.close();
        assertThat(admin).isNotNull();
    }
}
