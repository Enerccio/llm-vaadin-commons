package com.github.enerccio.llm.commons.domain.security.service;

import com.github.enerccio.llm.commons.api.ApiConfiguration;
import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;

import java.util.List;

/**
 * What the HTTP API offers to clients: the administrator's {@link ApiAccess} and the server's {@link ApiConfiguration}.
 */
public interface ApiAccessService {

    /** The administrator's choices, the defaults when never saved. Needs no user. */
    ApiAccess get() throws Exception;

    /**
     * Stores the choices.
     *
     * @throws SecurityException for someone who is not an administrator
     */
    void save(ApiAccess access) throws Exception;

    /** The server's configuration (the defaults when the application declares none). */
    ApiConfiguration configuration();

    /** What is offered now, in the order a client should prefer them: OAuth, keys, none. */
    List<AuthMethod> methods() throws Exception;

    /**
     * The user a call without credentials acts as when no auth is on, and the user a client on the server's own machine gets its
     * token for: the configured one, else the first administrator; null when there is none (yet). Needs no user.
     */
    User localUser() throws Exception;
}
