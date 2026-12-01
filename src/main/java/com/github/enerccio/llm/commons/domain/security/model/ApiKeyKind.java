package com.github.enerccio.llm.commons.domain.security.model;

/**
 * What an {@link ApiKey} is. Each kind has its own start of the text ({@code ApiKeyService.tokenStart(kind)}), so a text of one kind
 * never authenticates as another. Never rename a constant: stored by name.
 */
public enum ApiKeyKind {

    /** A key the user made in their settings, with the scopes they chose: {@code <prefix>_...}. */
    KEY(""),

    /**
     * The access token of a device the user approved with the OAuth device login: {@code <prefix>a_...}, short-lived, with the
     * device scopes.
     */
    OAUTH("a"),

    /** The refresh token of such a device ({@code <prefix>r_...}): gives a new pair of tokens; it authenticates no call. */
    REFRESH("r"),

    /**
     * The access token of a client on the server's own machine, fetched over the local socket: {@code <prefix>l_...}, short-lived,
     * with the device scopes, no refresh token (the client fetches a new one over the socket).
     */
    LOCAL("l");

    private final String marker;

    ApiKeyKind(String marker) {
        this.marker = marker;
    }

    /** What follows the application's key prefix in the text of this kind, before the {@code _}. */
    public String marker() {
        return marker;
    }

    /** Whether a client got it (not made by the user in the settings). */
    public boolean isClient() {
        return this != KEY;
    }
}
