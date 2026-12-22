package com.github.enerccio.llm.commons.ui;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Shows what a model streams to a page at most every {@link #DEFAULT_MILLIS} ms instead of once per piece: a worker thread calls
 * {@link #update} with every piece, the page runs only the latest update of each key, through {@code ui.access} and a push. An
 * update must show the whole state so far (the text written until now), since the updates before it are dropped.
 * <p>
 * The end of the stream (completion, error, cancel) calls {@link #flush} in its own {@code ui.access} before it changes the page:
 * the waiting updates run first, in order, and none runs after it. The waiting update is taken inside the page's access, so a timer
 * that fires late finds nothing to run.
 * <p>
 * The timer only says when: each run goes to the page on a virtual thread of its own, so a page whose session is slow keeps no other
 * page waiting. An update that throws does not stop the updates after it, nor the push; the first failure is thrown on once they ran.
 */
public final class UIUpdateThrottle {

    /** How often at most the page is updated, in ms. */
    public static final long DEFAULT_MILLIS = 120;

    private static final ScheduledExecutorService TIMER = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "ui-update-throttle");
        thread.setDaemon(true);
        return thread;
    });

    private final UI ui;
    private final long millis;
    private final LongSupplier clock;
    /** The latest update of each key that has not run, in the order the keys came. */
    private final Map<Object, Runnable> pending = new LinkedHashMap<>();
    private boolean scheduled;
    private long lastRun;

    /** Updates the page at most every {@link #DEFAULT_MILLIS} ms. */
    public UIUpdateThrottle(UI ui) {
        this(ui, DEFAULT_MILLIS);
    }

    /** Updates the page at most every {@code millis} ms. */
    public UIUpdateThrottle(UI ui, long millis) {
        this(ui, millis, System::currentTimeMillis);
    }

    UIUpdateThrottle(UI ui, long millis, LongSupplier clock) {
        this.ui = ui;
        this.millis = millis;
        this.clock = clock;
        lastRun = Long.MIN_VALUE / 2;
    }

    /** {@link #update(Object, Runnable)} with one key for the whole stream. */
    public void update(Runnable update) {
        update(this, update);
    }

    /**
     * Runs the update in the page soon, unless another update of the same key comes first; from any thread.
     *
     * @param key    what the update shows (the answer, the thinking): an update replaces only the waiting one of its key
     * @param update the change of the page; it shows the whole state so far
     */
    public void update(Object key, Runnable update) {
        long delay;
        synchronized (this) {
            pending.put(key, update);
            if (scheduled) {
                return;
            }
            scheduled = true;
            delay = Math.max(0, lastRun + millis - clock.getAsLong());
        }
        // the timer is one thread for every page: it hands the run over (ui.access may run the page's waiting accesses on its caller)
        TIMER.schedule(() -> {
            Thread.ofVirtual().name("ui-update").start(this::runInPage);
        }, delay, TimeUnit.MILLISECONDS);
    }

    /** Runs the waiting updates now, in the page: call it in {@code ui.access} (the session is held) at the end of the stream. */
    public void flush() {
        rethrow(runAll(take()));
    }

    /** Runs every update; the first failure (the later ones suppressed in it), null when none failed. */
    private static RuntimeException runAll(List<Runnable> updates) {
        RuntimeException failure = null;
        for (Runnable update : updates) {
            try {
                update.run();
            } catch (RuntimeException e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        }
        return failure;
    }

    private static void rethrow(RuntimeException failure) {
        if (failure != null) {
            throw failure;
        }
    }

    /** Drops the waiting updates. */
    public synchronized void cancel() {
        pending.clear();
    }

    private void runInPage() {
        try {
            ui.access(() -> {
                List<Runnable> updates = take();
                if (updates.isEmpty()) {
                    return;
                }
                RuntimeException failure = runAll(updates);
                UIPushGuard.push(ui);
                rethrow(failure);
            });
        } catch (UIDetachedException e) {
            cancel();
            synchronized (this) {
                scheduled = false;
            }
        }
    }

    private synchronized List<Runnable> take() {
        List<Runnable> updates = new ArrayList<>(pending.values());
        pending.clear();
        scheduled = false;
        lastRun = clock.getAsLong();
        return updates;
    }
}
