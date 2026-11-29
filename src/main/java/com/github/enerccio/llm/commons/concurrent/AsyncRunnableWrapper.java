package com.github.enerccio.llm.commons.concurrent;

import com.github.enerccio.llm.commons.Configuration;

/**
 * Runs work on another thread and, when {@link Configuration#isSaveAsyncStacks()} is on, adds the stack of the code that started it to its
 * failure.
 */
public class AsyncRunnableWrapper {
    private final Throwable stackframe;

    /** Keeps the stack of the caller when the configuration says so. */
    public AsyncRunnableWrapper(Configuration configuration) {
        if (configuration != null && configuration.isSaveAsyncStacks()) {
            this.stackframe = new AsyncException("Async Task Submission Origin");
        } else {
            this.stackframe = null;
        }
    }

    /** Runs the work; a failure carries the stack of the code that started it as a suppressed exception. */
    public void run(ThrowingRunnable runnable) throws Throwable {
        try {
            runnable.run();
        } catch (Throwable t) {
            if (stackframe != null) {
                t.addSuppressed(stackframe);
            }
            throw t;
        }
    }

    /** The stack of the code that started a work, added to its failure. */
    public static class AsyncException extends RuntimeException {
        /** An exception that records where the work was started. */
        public AsyncException(String message) {
            super(message);
        }
    }
}