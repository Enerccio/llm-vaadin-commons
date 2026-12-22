package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.components.TokenizerKey;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.domain.service.ImageTokenizer;
import com.github.enerccio.llm.commons.domain.service.TokenizerResolver;
import com.github.enerccio.llm.commons.domain.service.inference.LLMAttachment;
import com.github.enerccio.llm.commons.domain.service.impl.inference.tokenizer.EstimatedImageTokenizer;
import com.github.enerccio.llm.commons.domain.service.impl.inference.tokenizer.TokenizerStrategy;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A read-write transaction holds the database write lock, so the tokenizer must not call the model server meanwhile.
 */
class TokenizerServiceImplTest {

    private static final String TEXT = "The quick brown fox jumps over the lazy dog.";

    private final AtomicInteger remoteCalls = new AtomicInteger();

    private final TokenizerServiceImpl service = new TokenizerServiceImpl() {
        @Override
        protected TokenizerResolver resolverFor(AI ai) {
            return new TokenizerResolver() {
                @Override
                public TokenizerKey keyFor(AI ai) {
                    return TokenizerKey.of("remote-" + ((OpenAICompatible) ai).getUri());
                }

                @Override
                public List<ImageTokenizer> imageChain(TokenizerKey key, AI ai) {
                    return List.of(new ImageTokenizer() {
                        @Override
                        public String getName() {
                            return "REMOTE_IMAGES";
                        }

                        @Override
                        public long countImageTokens(AI ai, LLMAttachment image) {
                            remoteCalls.incrementAndGet();
                            if (((OpenAICompatible) ai).getUri().equals("broken")) {
                                throw new IllegalStateException("down");
                            }
                            return 42;
                        }
                    });
                }

                @Override
                public List<TokenizerStrategy> chain(TokenizerKey key, AI ai) {
                    return List.of(new TokenizerStrategy() {
                        @Override
                        public long countTokens(AI ai, String text) {
                            remoteCalls.incrementAndGet();
                            return 1000;
                        }

                        @Override
                        public String getName() {
                            return "REMOTE";
                        }
                    });
                }
            };
        }
    };

    @AfterEach
    void clearTransaction() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);
    }

    private static AI ai() {
        return ai(1L, "a");
    }

    private static AI ai(long id, String uri) {
        OpenAICompatible ai = new OpenAICompatible();
        ai.setId(id);
        ai.setUri(uri);
        return ai;
    }

    @Test
    void withoutTransactionTheModelServerCounts() throws Exception {
        assertThat(service.countTokens(ai(), TEXT)).isEqualTo(1000);
        assertThat(remoteCalls).hasValue(1);
    }

    @Test
    void readOnlyTransactionTheModelServerCounts() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);

        assertThat(service.countTokens(ai(), TEXT)).isEqualTo(1000);
        assertThat(remoteCalls).hasValue(1);
    }

    @Test
    void writeTransactionCountsApproximately() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);

        long tokens = service.countTokens(ai(), TEXT);

        assertThat(tokens).isEqualTo(service.countTokensApprox(TEXT)).isBetween(5L, 20L);
        assertThat(remoteCalls).hasValue(0);
    }

    @Test
    void aModelOnASharedGpuThatIsNotLoadedIsCountedApproximately() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean loaded = new java.util.concurrent.atomic.AtomicBoolean(false);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "gpuService", java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{com.github.enerccio.llm.commons.domain.service.GpuService.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("holds")) {
                        assertThat(args[0]).isEqualTo("lock-1");
                        return loaded.get();
                    }
                    throw new UnsupportedOperationException(method.getName());
                }));
        AI ai = ai();
        ai.setGpuLock("lock-1");

        assertThat(service.countTokens(ai, TEXT)).as("the server would load the model to count").isEqualTo(service.countTokensApprox(TEXT));
        assertThat(remoteCalls).hasValue(0);

        loaded.set(true);
        assertThat(service.countTokens(ai, TEXT)).as("the GPU holds the lock: the server counts").isEqualTo(1000);
        assertThat(remoteCalls).hasValue(1);
    }

    @Test
    void aisWithTheSameKeyShareTheProbedStrategy() throws Exception {
        service.countTokens(ai(1L, "a"), TEXT);
        service.countTokens(ai(2L, "a"), TEXT);

        // the strategy is validated by the first count, the second one runs it once, not probes again
        assertThat(remoteCalls).hasValue(2);
        assertThat(service.cachedStrategies()).isEqualTo(1);
    }

    @Test
    void aisWithAnotherKeyAreProbedSeparately() throws Exception {
        service.countTokens(ai(1L, "a"), TEXT);
        service.countTokens(ai(2L, "b"), TEXT);

        assertThat(service.cachedStrategies()).isEqualTo(2);
    }

    @Test
    void invalidatingAnAiForgetsTheStrategyOfItsKey() throws Exception {
        service.countTokens(ai(1L, "a"), TEXT);
        service.invalidateCache(1L);

        assertThat(service.cachedStrategies()).isZero();
    }

    @Test
    void anInterruptOfTheWorkThatCountsEndsTheCountAndKeepsTheStrategy() throws Exception {
        java.util.concurrent.CountDownLatch counting = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch counterInterrupted = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean block = new java.util.concurrent.atomic.AtomicBoolean();
        AtomicInteger calls = new AtomicInteger();
        TokenizerServiceImpl blocking = new TokenizerServiceImpl() {
            @Override
            protected TokenizerResolver resolverFor(AI ai) {
                return new TokenizerResolver() {
                    @Override
                    public TokenizerKey keyFor(AI ai) {
                        return TokenizerKey.of("blocking");
                    }

                    @Override
                    public List<TokenizerStrategy> chain(TokenizerKey key, AI ai) {
                        return List.of(new TokenizerStrategy() {
                            @Override
                            public long countTokens(AI ai, String text) throws Exception {
                                calls.incrementAndGet();
                                if (block.get()) {
                                    counting.countDown();
                                    try {
                                        Thread.sleep(60_000);
                                    } catch (InterruptedException e) {
                                        counterInterrupted.countDown();
                                        throw e;
                                    }
                                }
                                return 1000;
                            }

                            @Override
                            public String getName() {
                                return "BLOCKING";
                            }
                        });
                    }
                };
            }
        };
        blocking.countTokens(ai(), TEXT);
        assertThat(blocking.cachedStrategies()).isEqualTo(1);
        block.set(true);

        java.util.concurrent.CompletableFuture<Long> counted = new java.util.concurrent.CompletableFuture<>();
        java.util.concurrent.atomic.AtomicBoolean flag = new java.util.concurrent.atomic.AtomicBoolean();
        Thread work = Thread.ofPlatform().start(() -> {
            com.github.enerccio.llm.commons.domain.service.CancellationToken token =
                    new com.github.enerccio.llm.commons.domain.service.CancellationToken();
            try (var ignored = token.bind()) {
                long tokens = blocking.countTokens(ai(), TEXT);
                flag.set(Thread.currentThread().isInterrupted());
                counted.complete(tokens);
            } catch (Throwable e) {
                counted.completeExceptionally(e);
            }
        });
        assertThat(counting.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        work.interrupt();

        assertThat(counted.get(5, java.util.concurrent.TimeUnit.SECONDS)).as("the local estimate")
                .isEqualTo(blocking.countTokensApprox(TEXT));
        assertThat(flag).as("the work still sees its interrupt").isTrue();
        assertThat(counterInterrupted.await(5, java.util.concurrent.TimeUnit.SECONDS)).as("the count on the server ends too").isTrue();
        assertThat(calls).as("no strategy is probed after it").hasValue(2);
        assertThat(blocking.cachedStrategies()).as("the strategy did not fail").isEqualTo(1);
    }

    // ---- images

    /** A 1500 x 1000 PNG: 2000 tokens by the estimate. */
    private static LLMAttachment png() throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(1500, 1000, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", out);
        return LLMAttachment.of("image/png", out.toByteArray());
    }

    @Test
    void theProviderCountsTheImageWhenItsResolverCan() throws Exception {
        assertThat(service.countImageTokens(ai(), png())).isEqualTo(42);
        assertThat(remoteCalls).hasValue(1);
    }

    @Test
    void anImageIsEstimatedWhenTheProviderFails() throws Exception {
        assertThat(service.countImageTokens(ai(1L, "broken"), png())).isEqualTo(2000);
        assertThat(service.countImageTokensApprox(png())).isEqualTo(EstimatedImageTokenizer.estimate(1500, 1000)).isEqualTo(2000);
    }

    @Test
    void writeTransactionEstimatesTheImage() throws Exception {
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(false);

        assertThat(service.countImageTokens(ai(), png())).isEqualTo(2000);
        assertThat(remoteCalls).hasValue(0);
    }

    @Test
    void whatIsNotAnImageIsNotCounted() {
        assertThat(service.countImageTokens(ai(), null)).isZero();
        assertThat(service.countImageTokens(ai(), LLMAttachment.of(LLMAttachment.Kind.FILE, "application/pdf", "a.pdf", new byte[20]))).isZero();
        assertThat(remoteCalls).hasValue(0);
    }
}
