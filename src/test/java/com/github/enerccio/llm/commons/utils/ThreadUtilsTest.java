package com.github.enerccio.llm.commons.utils;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link ThreadUtils#executeInThread}: the work runs on another thread without the caller's thread locals, and is waited for. */
class ThreadUtilsTest {

    private static final ThreadLocal<String> LOCAL = new ThreadLocal<>();

    @Test
    void itRunsOnAFreshThreadAndWaits() {
        LOCAL.set("caller");
        AtomicReference<Thread> ran = new AtomicReference<>();
        AtomicReference<String> seen = new AtomicReference<>("not run");
        try {
            ThreadUtils.executeInThread(() -> {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                ran.set(Thread.currentThread());
                seen.set(LOCAL.get());
            });
        } finally {
            LOCAL.remove();
        }

        assertThat(ran.get()).as("done when it returns").isNotNull().isNotSameAs(Thread.currentThread());
        assertThat(seen.get()).isNull();
    }

    @Test
    void anInterruptedWaitKeepsTheInterrupt() {
        Thread.currentThread().interrupt();
        try {
            ThreadUtils.executeInThread(() -> {
            });
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
        }
    }
}
