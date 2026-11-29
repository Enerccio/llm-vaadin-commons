package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;

/**
 * Says which object (the application's container, a document for example) the requests an inference service starts on this
 * thread are made for, so that the tokens they cost are
 * counted for the object as well as for the user and the AI ({@link UsageService#record}, the statistics of the object
 * through a {@link UsageListener}). Without it a request counts for the AI only.
 * <pre>
 * try (UsageContext _ = UsageContext.open(document)) {
 *     service.stream(payload, protocol, callback);
 * }
 * </pre>
 * The scope only covers the call that starts the request: an inference service reads {@link #current()} in the calling thread
 * (before it hands the request to another one) and remembers the answer for the request, then counts the usage of the request
 * in its own threads with {@link #open(Long)} of that answer. An extension AI ({@code ExtensionAIFactory}) has to do the same
 * around its call of {@link UsageService#record}, the object is the one of the request, not of the thread that happens to run it.
 */
public final class UsageContext implements AutoCloseable {

    private static final ThreadLocal<Long> ACTIVE = new ThreadLocal<>();

    private final Long previous;

    private UsageContext(Long previous) {
        this.previous = previous;
    }

    /**
     * Starts the scope on this thread for the object (any entity the {@link UsageListener}s count for); close it
     * (try-with-resources) in the same thread. An object that is not saved counts for nothing.
     */
    public static UsageContext open(BaseEntity container) {
        return open(container == null ? null : container.getId());
    }

    /**
     * Starts the scope on this thread for the object with the id; {@code null} starts a scope of none, inside another one.
     */
    public static UsageContext open(Long manuscriptId) {
        UsageContext scope = new UsageContext(ACTIVE.get());
        if (manuscriptId == null) {
            ACTIVE.remove();
        } else {
            ACTIVE.set(manuscriptId);
        }
        return scope;
    }

    /**
     * @return the id of the object the request that is started on this thread now is made for, null outside of a scope
     */
    public static Long current() {
        return ACTIVE.get();
    }

    @Override
    public void close() {
        if (previous == null) {
            ACTIVE.remove();
        } else {
            ACTIVE.set(previous);
        }
    }
}
