package com.github.enerccio.llm.commons.domain.service;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Stops work that runs on another thread: the one who started it cancels, the work checks {@link #isCancelled()} or is told by its callback
 * and listeners. Cancelling twice does nothing.
 */
public class CancellationToken {
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile Runnable onCancelCallback;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** Cancels the work: runs the callback and the listeners once. */
    public void cancel() {
        if (cancelled.compareAndSet(false, true)) {
            Runnable callback = onCancelCallback;
            if (callback != null) {
                callback.run();
            }
            for (Runnable listener : listeners) {
                listener.run();
            }
        }
    }

    /** Whether the work was cancelled. */
    public boolean isCancelled() {
        return cancelled.get();
    }

    /** Sets the callback run when the work is cancelled (one; a second call replaces it). */
    public void setOnCancelCallback(Runnable callback) {
        this.onCancelCallback = callback;
    }

    /**
     * Adds a listener run when the token is cancelled (at once if it already is), besides the single callback of
     * {@link #setOnCancelCallback}.
     *
     * @return removes the listener again
     */
    public Runnable onCancel(Runnable listener) {
        listeners.add(listener);
        if (cancelled.get()) {
            listener.run();
        }
        return () -> listeners.remove(listener);
    }
}
