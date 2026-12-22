package com.github.enerccio.llm.commons.run;

import com.github.enerccio.llm.commons.domain.service.run.Runs;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The pause of a run: the step in hand goes on, the work holds at its gate until Resume, Stop or the timeout.
 */
class RunPauseTest {

    @AfterEach
    void tearDown() {
        Runs.reset();
    }

    private static Runs.Run pausable(Duration timeout) {
        return Runs.run("test", () -> "steps").onStop(() -> {
        }).pausable(() -> timeout).start();
    }

    /** Calls the gate on another thread, completes with whether it held. */
    private static CompletableFuture<Boolean> gate(Runs.Run run) {
        CompletableFuture<Boolean> held = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try {
                held.complete(run.awaitResume());
            } catch (Throwable e) {
                held.completeExceptionally(e);
            }
        });
        return held;
    }

    private static void waitUntilHolding(Runs.Run run) throws InterruptedException {
        long until = System.currentTimeMillis() + 5000;
        while (!run.isHolding() && System.currentTimeMillis() < until) {
            Thread.sleep(10);
        }
        assertThat(run.isHolding()).as("the work holds at its gate").isTrue();
    }

    @Test
    void aRunThatIsNotPausedGoesOnAtOnce() throws Exception {
        Runs.Run run = pausable(Duration.ZERO);

        assertThat(run.canPause()).isTrue();
        assertThat(run.awaitResume()).isFalse();
        assertThat(run.isHolding()).isFalse();
    }

    @Test
    void aRunWithoutAPauseCanNotBePaused() {
        Runs.Run run = Runs.run("test", () -> "steps").onStop(() -> {
        }).start();

        run.pause();

        assertThat(run.canPause()).isFalse();
        assertThat(run.isPaused()).isFalse();
    }

    @Test
    void aPausedRunHoldsAtItsGateUntilItIsResumed() throws Exception {
        Runs.Run run = pausable(Duration.ZERO);

        run.pause();
        CompletableFuture<Boolean> held = gate(run);
        waitUntilHolding(run);

        assertThat(run.isPaused()).isTrue();
        assertThat(run.getResumesAt()).as("zero waits until the user resumes it").isNull();
        assertThatThrownBy(() -> held.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);

        run.resume();

        assertThat(held.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(run.isPaused()).isFalse();
        assertThat(run.isHolding()).isFalse();
    }

    @Test
    void aPausedRunGoesOnByItselfWhenItsTimeoutPassed() throws Exception {
        Runs.Run run = pausable(Duration.ofMillis(400));

        run.pause();
        Instant before = Instant.now();
        CompletableFuture<Boolean> held = gate(run);
        waitUntilHolding(run);

        assertThat(run.getResumesAt()).isAfter(before);
        assertThat(held.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(Duration.between(before, Instant.now())).isGreaterThanOrEqualTo(Duration.ofMillis(350));
        assertThat(run.isPaused()).as("the pause is over").isFalse();
        assertThat(run.getResumesAt()).isNull();
    }

    @Test
    void stopEndsTheHoldOfAPausedRun() throws Exception {
        Runs.Run run = pausable(Duration.ZERO);

        run.pause();
        CompletableFuture<Boolean> held = gate(run);
        waitUntilHolding(run);
        run.stop();

        assertThat(held.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(run.isStopping()).isTrue();
        assertThat(run.canPause()).as("a run that stops is not paused any more").isFalse();
    }

    @Test
    void aStoppedRunGoesOnOnlyAfterItsStopActionRan() throws Exception {
        // the work sees the stop in its own state (set by the action), or it would take its next step
        java.util.concurrent.atomic.AtomicBoolean marked = new java.util.concurrent.atomic.AtomicBoolean();
        Runs.Run run = Runs.run("test", () -> "steps").onStop(() -> {
            try {
                Thread.sleep(300);       // longer than a check of the gate
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            marked.set(true);
        }).pausable(() -> Duration.ZERO).start();
        run.pause();
        CompletableFuture<Boolean> seen = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try {
                run.awaitResume();
                seen.complete(marked.get());
            } catch (Throwable e) {
                seen.completeExceptionally(e);
            }
        });
        waitUntilHolding(run);

        Thread.ofVirtual().start(run::stop);

        assertThat(seen.get(5, TimeUnit.SECONDS)).as("the stop action ran before the work went on").isTrue();
    }

    @Test
    void aRunPausedWithAnotherHoldsWhileTheOtherIsPausedAndItsResumeResumesBoth() throws Exception {
        Runs.Run planner = pausable(Duration.ZERO);
        Runs.Run step = Runs.run("test", () -> "after").onStop(() -> {
        }).pausable(() -> Duration.ZERO).pausedWith(planner).start();

        planner.pause();
        CompletableFuture<Boolean> held = gate(step);
        waitUntilHolding(step);

        assertThat(step.isPaused()).as("only the other run was paused").isFalse();

        step.resume();

        assertThat(held.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(planner.isPaused()).as("Resume lets everything that holds it go on").isFalse();
    }

    @Test
    void theTimeoutOfARunPausedWithAnotherEndsThePauseOfBoth() throws Exception {
        Runs.Run planner = pausable(Duration.ZERO);
        Runs.Run step = Runs.run("test", () -> "after").onStop(() -> {
        }).pausable(() -> Duration.ofMillis(200)).pausedWith(planner).start();

        planner.pause();
        CompletableFuture<Boolean> held = gate(step);

        assertThat(held.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(planner.isPaused()).as("nobody resumed it: the timeout did").isFalse();
    }

    @Test
    void aRunPausedWithAnotherGoesOnWhenTheOtherIsStopped() throws Exception {
        Runs.Run planner = pausable(Duration.ZERO);
        Runs.Run step = Runs.run("test", () -> "after").onStop(() -> {
        }).pausable(() -> Duration.ZERO).pausedWith(planner).start();

        planner.pause();
        CompletableFuture<Boolean> held = gate(step);
        waitUntilHolding(step);
        Instant before = Instant.now();
        planner.stop();

        assertThat(held.get(5, TimeUnit.SECONDS)).as("the pause of a stopped run holds nobody").isTrue();
        assertThat(Duration.between(before, Instant.now())).as("its gate is woken, not found at a check")
                .isLessThan(Duration.ofMillis(400));
        assertThat(step.isHolding()).isFalse();
        assertThat(step.awaitResume()).as("nor the gates after it").isFalse();
    }

    @Test
    void stopOpensTheGateOfARunWithoutAWayToStop() throws Exception {
        Runs.Run run = Runs.run("test", () -> "steps").pausable(() -> Duration.ZERO).start();

        run.pause();
        CompletableFuture<Boolean> held = gate(run);
        waitUntilHolding(run);
        run.stop();

        assertThat(held.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(run.isStopping()).as("nothing of its own stops it").isFalse();
        assertThat(run.canPause()).isFalse();
        assertThat(run.awaitResume()).isFalse();
    }

    @Test
    void theStopOfARunOpensTheGateOfItsPartOnceItsStopActionRan() throws Exception {
        // the part has no way to stop of its own: its work sees the stop in what the action of the run above marked
        java.util.concurrent.atomic.AtomicBoolean marked = new java.util.concurrent.atomic.AtomicBoolean();
        Runs.Run whole = Runs.run("test", () -> "whole").onStop(() -> {
            try {
                Thread.sleep(300);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            marked.set(true);
        }).start();
        Runs.Run part = Runs.run("test", () -> "part").partOf(whole).pausable(() -> Duration.ZERO).start();
        part.pause();
        CompletableFuture<Boolean> seen = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try {
                part.awaitResume();
                seen.complete(marked.get());
            } catch (Throwable e) {
                seen.completeExceptionally(e);
            }
        });
        waitUntilHolding(part);

        Thread.ofVirtual().start(whole::stop);

        assertThat(seen.get(5, TimeUnit.SECONDS)).as("the stop action ran before the part went on").isTrue();
        assertThat(part.isHolding()).isFalse();
    }

    @Test
    void anEndedRunNeitherHoldsNorCanBePaused() throws Exception {
        Runs.Run run = pausable(Duration.ZERO);

        run.pause();
        CompletableFuture<Boolean> held = gate(run);
        waitUntilHolding(run);
        run.end();

        assertThat(held.get(5, TimeUnit.SECONDS)).isTrue();
        assertThat(run.canPause()).isFalse();
        assertThat(run.isPaused()).isFalse();
    }
}
