package com.github.enerccio.llm.commons.inference;

import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.domain.service.CancellationToken;
import com.github.enerccio.llm.commons.domain.service.InferenceListener;
import com.github.enerccio.llm.commons.domain.service.InferenceListener.Outcome;
import com.github.enerccio.llm.commons.domain.service.InferenceListener.Request;
import com.github.enerccio.llm.commons.domain.service.InferenceListener.Response;
import com.github.enerccio.llm.commons.domain.service.InferenceService;
import com.github.enerccio.llm.commons.domain.service.InferenceService.InferenceResultCallback;
import com.github.enerccio.llm.commons.domain.service.InferenceSession;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import com.github.enerccio.llm.commons.domain.service.inference.LLMRole;
import com.github.enerccio.llm.commons.domain.service.structured.SchemaCheck;
import com.github.enerccio.llm.commons.test.InferenceCollector;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.llm.MockLLMResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link InferenceSession#addListener}: a listener sees what is sent and what comes back (the reasoning too), with the kind
 * of work, whichever call started the request, and how it ended (completed, failed, stopped).
 */
class InferenceListenerTest extends PlatformTestBase {

    private static final List<LLMChatMessage> PAYLOAD = List.of(
            LLMChatMessage.of(LLMRole.SYSTEM, "Be brief."), LLMChatMessage.of(LLMRole.USER, "Hello."));

    /** Remembers the requests and the end of each one. */
    private static class Recorder implements InferenceListener {
        final List<Request> requests = new ArrayList<>();
        final List<CompletableFuture<Response>> responses = new ArrayList<>();
        final List<String> chunks = Collections.synchronizedList(new ArrayList<>());

        @Override
        public synchronized Observation onRequest(Request request) {
            CompletableFuture<Response> end = new CompletableFuture<>();
            requests.add(request);
            responses.add(end);
            return new Observation() {
                @Override
                public void onChunk(InferenceService.ChunkType type, String text) {
                    chunks.add(type + ":" + text);
                }

                @Override
                public void onFinish(Response response) {
                    end.complete(response);
                }
            };
        }

        Response response(int index) throws Exception {
            return responses.get(index).get(10, TimeUnit.SECONDS);
        }
    }

    @Autowired
    private AIService aiService;

    private Recorder recorder;

    private Recorder install() {
        recorder = new Recorder();
        InferenceSession.addListener(recorder);
        return recorder;
    }

    @AfterEach
    void removeListener() {
        if (recorder != null) {
            InferenceSession.removeListener(recorder);
        }
    }

    @Test
    void streamIsReportedWithRequestKindModelReasoningAndAnswer() throws Exception {
        login();
        OpenAICompatible ai = createAI();
        Recorder seen = install();
        llm.enqueue(MockLLMResponse.chunks("Hi ", "there").withReasoning("thinking..."));

        InferenceCollector collector = new InferenceCollector();
        try (InferenceSession _ = InferenceSession.open(InferenceSession.ANNOTATE)) {
            inferenceServices.forAI(ai).stream(PAYLOAD, null, collector);
        }
        collector.await(Duration.ofSeconds(10));

        Request request = seen.requests.get(0);
        assertThat(request.kind()).isEqualTo(InferenceSession.ANNOTATE);
        assertThat(request.aiName()).isEqualTo(ai.getName());
        assertThat(request.model()).isEqualTo(ai.getModel());
        assertThat(request.messages()).extracting(InferenceListener.Message::role).containsExactly("SYSTEM", "USER");
        assertThat(request.messages().get(1).content()).isEqualTo("Hello.");

        Response response = seen.response(0);
        assertThat(response.outcome()).isEqualTo(Outcome.COMPLETED);
        assertThat(response.text()).isEqualTo("Hi there");
        assertThat(response.reasoning()).isEqualTo("thinking...");
        assertThat(response.error()).isNull();
        // the pieces arrived before the end, reasoning first
        assertThat(seen.chunks).startsWith("REASONING:thinking...").contains("RESPONSE:Hi ", "RESPONSE:there");
    }

    @Test
    void requestOutsideOfAScopeHasNoKind() throws Exception {
        login();
        Recorder seen = install();
        llm.enqueue(MockLLMResponse.text("ok"));

        InferenceCollector collector = new InferenceCollector();
        inferenceServices.forAI(createAI()).stream(PAYLOAD, null, collector);
        collector.await(Duration.ofSeconds(10));

        assertThat(seen.requests.get(0).kind()).isNull();
        assertThat(seen.response(0).outcome()).isEqualTo(Outcome.COMPLETED);
    }

    @Test
    void inferIsReported() throws Exception {
        login();
        Recorder seen = install();
        llm.enqueue(MockLLMResponse.text("whole answer"));

        CompletableFuture<String> done = new CompletableFuture<>();
        try (InferenceSession _ = InferenceSession.open("reviewer")) {
            inferenceServices.forAI(createAI()).infer(PAYLOAD, new InferenceResultCallback() {
                public void onResult(String text, SchemaCheck check) {
                    done.complete(text);
                }

                public void onCancel() {
                    done.cancel(true);
                }

                public void onError(Throwable exception) {
                    done.completeExceptionally(exception);
                }
            });
        }

        assertThat(done.get(10, TimeUnit.SECONDS)).isEqualTo("whole answer");
        assertThat(seen.requests.get(0).kind()).isEqualTo("reviewer");
        assertThat(seen.response(0).text()).isEqualTo("whole answer");
    }

    @Test
    void failedRequestIsReportedAsFailed() throws Exception {
        login();
        Recorder seen = install();
        llm.enqueue(MockLLMResponse.error(500, "the server is on fire"));

        InferenceCollector collector = new InferenceCollector();
        inferenceServices.forAI(createAI()).stream(PAYLOAD, null, collector);
        collector.await(Duration.ofSeconds(10));

        Response response = seen.response(0);
        assertThat(response.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(response.error()).isNotBlank();
    }

    @Test
    void stoppedRequestIsReportedAsCancelledWithWhatCame() throws Exception {
        login();
        Recorder seen = install();
        llm.enqueue(MockLLMResponse.split("a slow answer that streams word by word", 3).chunkDelay(Duration.ofMillis(100)));

        InferenceCollector collector = new InferenceCollector();
        CancellationToken token = inferenceServices.forAI(createAI()).stream(PAYLOAD, null, collector);
        for (int i = 0; i < 200 && seen.chunks.isEmpty(); i++) {
            Thread.sleep(25);
        }
        token.cancel();

        Response response = seen.response(0);
        assertThat(response.outcome()).isEqualTo(Outcome.CANCELLED);
        assertThat(response.text()).startsWith("a s");
        assertThat(response.error()).isNull();
    }

    @Test
    void aStreamStoppedWhileTheModelThinksIsReportedWithTheReasoningThatCame() throws Exception {
        login();
        Recorder seen = install();
        llm.enqueue(MockLLMResponse.text("never read").withReasoning("first ", "second ", "third ", "fourth ", "fifth ", "sixth ")
                .chunkDelay(Duration.ofMillis(150)));

        CancellationToken token = inferenceServices.forAI(createAI()).stream(PAYLOAD, null, new InferenceCollector());
        stopAfterTheFirstPieces(seen, token);

        Response response = seen.response(0);
        assertThat(response.outcome()).isEqualTo(Outcome.CANCELLED);
        assertThat(response.reasoning()).startsWith("first second ");
        assertThat(response.text()).isEmpty();
    }

    @Test
    void aRoundStoppedWhileTheModelThinksIsReportedWithTheReasoningThatCame() throws Exception {
        login();
        Recorder seen = install();
        llm.enqueue(MockLLMResponse.text("never read").withReasoning("first ", "second ", "third ", "fourth ", "fifth ", "sixth ")
                .chunkDelay(Duration.ofMillis(150)));

        CancellationToken token = inferenceServices.forAI(createAI()).round(PAYLOAD, null, null, new InferenceService.InferenceRoundCallback() {
            @Override
            public void onRound(String text, List<com.github.enerccio.llm.commons.domain.service.inference.LLMToolCall> calls,
                                InferenceService.RoundUsage usage) {
            }

            @Override
            public void onCancel() {
            }

            @Override
            public void onError(Throwable exception) {
            }
        });
        stopAfterTheFirstPieces(seen, token);

        Response response = seen.response(0);
        assertThat(response.outcome()).isEqualTo(Outcome.CANCELLED);
        assertThat(response.reasoning()).startsWith("first second ");
    }

    @Test
    void aStreamTheCallerEndsIsReportedAsCancelledAndGivesItsConnectionBack() throws Exception {
        login();
        Recorder seen = install();
        OpenAICompatible ai = createAI();
        ai.setMaxConcurrentRequests(1);
        aiService.save(ai);
        llm.enqueue(MockLLMResponse.text("never read").withReasoning("first ", "second ", "third "), MockLLMResponse.text("next"));

        inferenceServices.forAI(ai).stream(PAYLOAD, null, new InferenceService.InferenceAsyncCallback() {
            @Override
            public void onChunk(InferenceService.InferenceAsyncController controller, InferenceService.ChunkType chunkType, String text) {
                if (text.startsWith("second")) {
                    controller.terminateInference();
                } else {
                    controller.continueInference();
                }
            }

            @Override
            public void onCompletion() {
            }

            @Override
            public void onCancel() {
            }

            @Override
            public void onError(Throwable exception) {
            }

            @Override
            public boolean isDead() {
                return false;
            }
        });

        Response response = seen.response(0);
        assertThat(response.outcome()).isEqualTo(Outcome.CANCELLED);
        assertThat(response.reasoning()).isEqualTo("first second ");
        // the only connection of the AI is free again
        InferenceCollector next = new InferenceCollector();
        inferenceServices.forAI(ai).stream(PAYLOAD, null, next);
        assertThat(next.await(Duration.ofSeconds(10))).isEqualTo(InferenceCollector.Outcome.COMPLETED);
    }

    private static void stopAfterTheFirstPieces(Recorder seen, CancellationToken token) throws Exception {
        for (int i = 0; i < 400 && seen.chunks.size() < 2; i++) {
            Thread.sleep(25);
        }
        token.cancel();
    }

    @Test
    void failingListenerDoesNotBreakTheRequest() throws Exception {
        login();
        InferenceListener broken = request -> {
            throw new IllegalStateException("broken listener");
        };
        InferenceSession.addListener(broken);
        try {
            llm.enqueue(MockLLMResponse.text("fine"));
            InferenceCollector collector = new InferenceCollector();
            inferenceServices.forAI(createAI()).stream(PAYLOAD, null, collector);

            assertThat(collector.await(Duration.ofSeconds(10))).isEqualTo(InferenceCollector.Outcome.COMPLETED);
            assertThat(collector.getResponse()).isEqualTo("fine");
        } finally {
            InferenceSession.removeListener(broken);
        }
    }

    @Test
    void removedListenerSeesNothing() throws Exception {
        login();
        OpenAICompatible ai = createAI();
        Recorder seen = install();
        InferenceSession.removeListener(seen);
        // the job log keeps its own listener, so the service is wrapped either way
        InferenceService plain = inferenceServices.forAI(ai);

        llm.enqueue(MockLLMResponse.text("ok"));
        InferenceCollector collector = new InferenceCollector();
        plain.stream(PAYLOAD, null, collector);
        collector.await(Duration.ofSeconds(10));
        assertThat(seen.requests).isEmpty();
    }
}
