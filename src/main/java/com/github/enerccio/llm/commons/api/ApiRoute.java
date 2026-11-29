package com.github.enerccio.llm.commons.api;

import java.util.Map;

/**
 * A call of the HTTP API that the application or an extension adds to the library's: a Spring bean of the application, or
 * registered by an extension with {@link ApiDispatcher#registerRoute} (and unregistered when it is unloaded).
 * <p>
 * The dispatcher authenticates the key, makes the request context of its user and checks the {@link ApiDocs.Route#scope() scope}
 * before {@link #handle} runs, and maps the exceptions as for its own calls ({@link ApiException} to its status,
 * {@link SecurityException} 403, {@link IllegalArgumentException} 400, {@link IllegalStateException} 409). The route is also listed
 * in the OpenAPI description. A route can't take a path of the library's calls or of another route, nor one under {@code /admin}.
 */
public interface ApiRoute {

    /**
     * The method, the path after {@value ApiDispatcher#PREFIX} ({@code /folders}, {@code /folders/{folder}}: a {@code {name}}
     * segment matches any one segment and is a {@link ApiCall#parameter parameter} of the call), the scope (null for any key) and
     * the description of the call.
     */
    ApiDocs.Route route();

    /**
     * The descriptions of the {@code {name}} segments of the path, for the OpenAPI description.
     */
    default Map<String, String> pathParameters() {
        return Map.of();
    }

    /**
     * Answers the call, in the request context of the key's user.
     */
    ApiResponse handle(ApiCall call) throws Exception;
}
