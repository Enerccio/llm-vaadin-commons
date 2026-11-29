package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;

import java.util.Map;
import java.util.Set;

/**
 * A call answered by an {@link ApiRoute}: the request, the values of the {@code {name}} segments of the route's path and the key.
 */
public record ApiCall(ApiRequest request, Map<String, String> parameters, ApiKeyService.Principal principal) {

    /** A call with an unmodifiable copy of the parameters. */
    public ApiCall {
        parameters = Map.copyOf(parameters);
    }

    /** The value of the {@code {name}} segment of the path, null when the route has none of that name. */
    public String parameter(String name) {
        return parameters.get(name);
    }

    /** The user of the key (a copy of the session's; the services resolve the current user themselves). */
    public User user() {
        return principal.user();
    }

    /** The scopes of the key. */
    public Set<ApiScope> scopes() {
        return principal.scopes();
    }
}
