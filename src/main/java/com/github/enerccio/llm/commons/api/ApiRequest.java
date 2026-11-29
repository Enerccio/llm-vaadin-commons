package com.github.enerccio.llm.commons.api;

import java.util.Locale;
import java.util.Map;

/**
 * A call of the HTTP API as {@link ApiDispatcher} sees it, without the servlet.
 *
 * @param method        {@code GET}, {@code POST}, {@code PUT}, {@code DELETE}
 * @param path          the path after the context, {@code /api/v1/version}
 * @param query         the query parameters (the first value of each)
 * @param authorization the {@code Authorization} header, null when there is none
 * @param body          the body, empty when there is none
 */
public record ApiRequest(String method, String path, Map<String, String> query, String authorization, byte[] body) {

    /** A request; a {@code null} query is empty, a {@code null} body has no bytes. */
    public ApiRequest {
        query = query == null ? Map.of() : Map.copyOf(query);
        body = body == null ? new byte[0] : body;
    }

    /** The value of a query parameter, {@code null} when the call has none. */
    public String query(String name) {
        return query.get(name);
    }

    /**
     * A query parameter that is true or false: present without a value, {@code true}, {@code 1} or {@code yes} is true; absent,
     * {@code false}, {@code 0} or {@code no} false.
     *
     * @throws ApiException 400 for any other value
     */
    public boolean flag(String name) {
        String value = query.get(name);
        if (value == null) {
            return false;
        }
        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "", "true", "1", "yes" -> true;
            case "false", "0", "no" -> false;
            default -> throw new ApiException(400, name + " is true or false");
        };
    }
}
