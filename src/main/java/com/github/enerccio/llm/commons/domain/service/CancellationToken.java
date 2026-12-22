package com.github.enerccio.llm.commons.domain.service;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Stops work that runs on another thread: the one who started it cancels, the work checks {@link #isCancelled()} or is told by its callback
 * and listeners. Cancelling twice does nothing.
 * <p>
 * A token can be {@link #bind() bound} to the thread that does the work: what that work calls without the token in its arguments
 * (the count of tokens by the model's server) finds it with {@link #current()} and does not keep the work waiting once it is cancelled.
 */
public class CancellationToken {
    private static final ThreadLocal<CancellationToken> CURRENT = new ThreadLocal<>();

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
     * {@link #setOnCancelCallback}. It runs once, also when it is added while another thread cancels the token.
     *
     * @return removes the listener again
     */
    public Runnable onCancel(Runnable listener) {
        // added while the token is cancelled, it is met by the cancel and by the check below: it runs for the first of them only
        AtomicBoolean ran = new AtomicBoolean();
        Runnable once = () -> {
            if (ran.compareAndSet(false, true)) {
                listener.run();
            }
        };
        listeners.add(once);
        if (cancelled.get()) {
            once.run();
        }
        return () -> listeners.remove(once);
    }

    /**
     * Makes this the token of the current thread until the result is closed (the one bound before comes back then).
     */
    public Binding bind() {
        CancellationToken before = CURRENT.get();
        CURRENT.set(this);
        return () -> {
            if (before == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(before);
            }
        };
    }

    /** The token bound to the current thread, null when there is none. */
    public static CancellationToken current() {
        return CURRENT.get();
    }

    /** Ends a {@link #bind() binding}. */
    public interface Binding extends AutoCloseable {
        @Override
        void close();
    }
}
