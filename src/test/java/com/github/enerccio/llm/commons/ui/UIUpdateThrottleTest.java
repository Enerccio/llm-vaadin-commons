package com.github.enerccio.llm.commons.ui;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.Command;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link UIUpdateThrottle}: many updates from a stream reach the page as few accesses, each with the latest state of every key,
 * and the end of the stream runs what is waiting first, nothing after it.
 */
class UIUpdateThrottleTest {

    /** A page whose accesses wait in a queue until the test runs them, as they wait for the session lock. */
    private static final class QueuedUI extends UI {
        final LinkedBlockingQueue<Command> accesses = new LinkedBlockingQueue<>();
        final AtomicInteger pushes = new AtomicInteger();

        final List<Thread> callers = new java.util.concurrent.CopyOnWriteArrayList<>();

        @Override
        public Future<Void> access(Command command) {
            callers.add(Thread.currentThread());
            accesses.add(command);
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public void push() {
            pushes.incrementAndGet();
        }

        /** Runs the next access, waiting for the timer. */
        boolean runNext() throws InterruptedException {
            Command command = accesses.poll(2, TimeUnit.SECONDS);
            if (command == null) {
                return false;
            }
            command.execute();
            return true;
        }
    }

    @Test
    void manyUpdatesBecomeOneAccessWithTheLatestOfEachKey() throws Exception {
        QueuedUI ui = new QueuedUI();
        UIUpdateThrottle throttle = new UIUpdateThrottle(ui, 50);
        List<String> shown = new ArrayList<>();

        for (int i = 1; i <= 100; i++) {
            String text = "answer " + i;
            throttle.update("answer", () -> shown.add(text));
            if (i == 10) {
                throttle.update("thinking", () -> shown.add("thinking 10"));
            }
        }
        assertThat(ui.runNext()).isTrue();

        assertThat(shown).as("the latest of each key, in the order the keys came").containsExactly("answer 100", "thinking 10");
        assertThat(ui.pushes).hasValue(1);
        assertThat(ui.accesses).isEmpty();
    }

    @Test
    void theEndRunsWhatWaitsAndALateTimerRunsNothing() throws Exception {
        QueuedUI ui = new QueuedUI();
        UIUpdateThrottle throttle = new UIUpdateThrottle(ui, 50);
        List<String> shown = new ArrayList<>();

        throttle.update(() -> shown.add("1"));
        throttle.update(() -> shown.add("2"));
        // the end of the stream comes in its own access, before the timer's
        throttle.flush();
        shown.add("end");
        assertThat(ui.runNext()).as("the timer's access").isTrue();

        assertThat(shown).containsExactly("2", "end");
        assertThat(ui.pushes).as("an access with nothing to show does not push").hasValue(0);
    }

    @Test
    void updatesAfterARunWaitForTheInterval() throws Exception {
        long[] now = {1_000};
        QueuedUI ui = new QueuedUI();
        UIUpdateThrottle throttle = new UIUpdateThrottle(ui, 100, () -> now[0]);
        List<String> shown = new ArrayList<>();

        throttle.update(() -> shown.add("1"));
        assertThat(ui.runNext()).isTrue();
        throttle.update(() -> shown.add("2"));
        long start = System.nanoTime();
        assertThat(ui.runNext()).isTrue();

        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).as("the next run waits for the interval").isGreaterThanOrEqualTo(80);
        assertThat(shown).containsExactly("1", "2");
    }

    @Test
    void cancelDropsWhatWaits() throws Exception {
        QueuedUI ui = new QueuedUI();
        UIUpdateThrottle throttle = new UIUpdateThrottle(ui, 50);
        List<String> shown = new ArrayList<>();

        throttle.update(() -> shown.add("1"));
        throttle.cancel();
        assertThat(ui.runNext()).isTrue();

        assertThat(shown).isEmpty();
    }

    @Test
    void theTimerHandsTheRunOverSoThatASlowPageKeepsNoOtherWaiting() throws Exception {
        // a page whose access runs on its caller, as Vaadin does when the session is free, and takes long
        java.util.concurrent.CountDownLatch slowEntered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        UI slow = new UI() {
            @Override
            public Future<Void> access(Command command) {
                slowEntered.countDown();
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return CompletableFuture.completedFuture(null);
            }
        };
        QueuedUI other = new QueuedUI();
        List<String> shown = new ArrayList<>();
        try {
            new UIUpdateThrottle(slow, 10).update(() -> {
            });
            assertThat(slowEntered.await(2, TimeUnit.SECONDS)).isTrue();

            new UIUpdateThrottle(other, 10).update(() -> shown.add("other"));

            assertThat(other.runNext()).as("the other page is reached while the slow one is busy").isTrue();
            assertThat(shown).containsExactly("other");
            assertThat(other.callers).allSatisfy(thread -> assertThat(thread.isVirtual()).isTrue());
        } finally {
            release.countDown();
        }
    }

    @Test
    void anUpdateThatThrowsLosesNeitherTheRestOfItsBatchNorThePush() throws Exception {
        QueuedUI ui = new QueuedUI();
        UIUpdateThrottle throttle = new UIUpdateThrottle(ui, 50);
        List<String> shown = new ArrayList<>();

        throttle.update("answer", () -> {
            throw new IllegalStateException("answer broke");
        });
        throttle.update("thinking", () -> shown.add("thinking"));

        org.assertj.core.api.Assertions.assertThatThrownBy(ui::runNext).isInstanceOf(IllegalStateException.class)
                .hasMessage("answer broke");
        assertThat(shown).containsExactly("thinking");
        assertThat(ui.pushes).hasValue(1);

        throttle.update("answer", () -> {
            throw new IllegalStateException("answer broke");
        });
        throttle.update("thinking", () -> shown.add("thinking 2"));
        org.assertj.core.api.Assertions.assertThatThrownBy(throttle::flush).isInstanceOf(IllegalStateException.class);
        assertThat(shown).as("the end of the stream runs the rest too").containsExactly("thinking", "thinking 2");
    }
}
