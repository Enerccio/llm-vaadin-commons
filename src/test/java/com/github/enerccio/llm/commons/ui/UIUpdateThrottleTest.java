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

        @Override
        public Future<Void> access(Command command) {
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
}
