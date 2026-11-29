package com.github.enerccio.llm.commons.domain.service;

import java.util.concurrent.Callable;

/**
 * Work of the application itself, not of the user on the thread: a data migration that rewrites the rows of every user, bookkeeping on a
 * row of whoever it belongs to. Inside {@link #call} the owner check of the owned services' writes is off (the reads stay scoped to the
 * user as always). Only for code of the application that would be correct for every user; never around something a user asked for.
 */
public final class ApplicationWork {

    private static final ThreadLocal<Integer> DEPTH = ThreadLocal.withInitial(() -> 0);

    private ApplicationWork() {
    }

    /** Runs the work with the owner check off on this thread, nested calls included. */
    public static <V> V call(Callable<V> work) throws Exception {
        DEPTH.set(DEPTH.get() + 1);
        try {
            return work.call();
        } finally {
            int depth = DEPTH.get() - 1;
            if (depth == 0) {
                DEPTH.remove();
            } else {
                DEPTH.set(depth);
            }
        }
    }

    /** Whether the thread runs inside {@link #call}. */
    public static boolean isActive() {
        return DEPTH.get() > 0;
    }
}
