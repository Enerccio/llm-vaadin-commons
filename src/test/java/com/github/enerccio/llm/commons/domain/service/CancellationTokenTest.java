package com.github.enerccio.llm.commons.domain.service;

import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link CancellationToken}: a listener hears the cancel once, whenever it is added.
 */
class CancellationTokenTest {

    @Test
    void aListenerHearsTheCancelOnce() {
        CancellationToken token = new CancellationToken();
        AtomicInteger heard = new AtomicInteger();
        token.onCancel(heard::incrementAndGet);

        token.cancel();
        token.cancel();

        assertThat(heard).hasValue(1);
        assertThat(token.isCancelled()).isTrue();
    }

    @Test
    void aListenerAddedAfterTheCancelRunsAtOnce() {
        CancellationToken token = new CancellationToken();
        token.cancel();
        AtomicInteger heard = new AtomicInteger();

        token.onCancel(heard::incrementAndGet);

        assertThat(heard).hasValue(1);
    }

    @Test
    void aRemovedListenerHearsNothing() {
        CancellationToken token = new CancellationToken();
        AtomicInteger heard = new AtomicInteger();
        token.onCancel(heard::incrementAndGet).run();

        token.cancel();

        assertThat(heard).hasValue(0);
    }

    @Test
    void aListenerAddedWhileTheTokenIsCancelledRunsOnce() {
        // the callback runs inside cancel(), before the listeners: what it adds is met by the cancel too
        CancellationToken token = new CancellationToken();
        AtomicInteger heard = new AtomicInteger();
        token.setOnCancelCallback(() -> token.onCancel(heard::incrementAndGet));

        token.cancel();

        assertThat(heard).hasValue(1);
    }

    @Test
    void listenersAddedByAnotherThreadDuringTheCancelRunOnce() throws Exception {
        for (int round = 0; round < 200; round++) {
            CancellationToken token = new CancellationToken();
            AtomicInteger heard = new AtomicInteger();
            CountDownLatch start = new CountDownLatch(1);
            Thread adder = Thread.ofPlatform().start(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    return;
                }
                for (int i = 0; i < 50; i++) {
                    token.onCancel(heard::incrementAndGet);
                }
            });
            start.countDown();
            token.cancel();
            adder.join();

            assertThat(heard).hasValue(50);
        }
    }
}
