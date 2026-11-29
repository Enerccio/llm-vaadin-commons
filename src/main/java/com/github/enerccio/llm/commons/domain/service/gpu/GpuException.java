package com.github.enerccio.llm.commons.domain.service.gpu;

/** The GPU could not be taken: a step failed, or the wait was cancelled. */
public class GpuException extends Exception {

    private final boolean cancelled;

    /** The GPU could not be taken. */
    public GpuException(String message) {
        this(message, null, false);
    }

    /** The GPU could not be taken, with the cause. */
    public GpuException(String message, Throwable cause) {
        this(message, cause, false);
    }

    private GpuException(String message, Throwable cause, boolean cancelled) {
        super(message, cause);
        this.cancelled = cancelled;
    }

    /** The wait for the GPU was cancelled by the caller or its thread was interrupted. */
    public static GpuException cancelled() {
        return new GpuException("Cancelled", null, true);
    }

    /** Whether the wait was cancelled (not a failure of a step). */
    public boolean isCancelled() {
        return cancelled;
    }
}
