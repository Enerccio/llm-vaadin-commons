package com.github.enerccio.llm.commons.concurrent;

/** Work that may throw anything. */
public interface ThrowingRunnable {

    /** Does the work. */
    void run() throws Throwable;

}
