package com.github.enerccio.llm.commons.bound;

import com.github.enerccio.llm.commons.domain.security.model.User;

/**
 * The request context of a call of the HTTP API ({@code ApiDispatcher}): the user of the key and a {@link SessionPoint} (an {@code AgenticSessionPoint}) that
 * holds the target the call is aimed at (none for a call that is not about one). No session of the container is made for the call. An
 * asynchronous command started by the call keeps the context until it ends. See {@link DetachedRequestAttributes}.
 */
public final class ApiRequestAttributes extends DetachedRequestAttributes {

    /** The request context of an API call made by the user, with its session point. */
    public ApiRequestAttributes(User user, SessionPoint sessionPoint) {
        super("api", user, sessionPoint);
    }
}
