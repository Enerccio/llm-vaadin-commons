package com.github.enerccio.llm.commons.domain.security.service;

import java.util.List;

/**
 * The OAuth authorization code grant with PKCE (OAuth 2.1), for clients that open a browser (MCP clients: an agent's app or website).
 * A client registers itself ({@link #register}, RFC 7591), sends the browser to the authorization request ({@link #start}), the user
 * logs in and allows it in the UI ({@link #approve}) or not ({@link #deny}), the browser returns to the client with a code, and the
 * client exchanges the code and its PKCE verifier for the pair of tokens a device gets ({@link #exchange},
 * {@link ApiKeyService#issueDevice}). The tokens are then the user's clients in the list of API keys, where they are revoked.
 * <p>
 * Clients are public (no secret) and anyone may register one, so a registration proves nothing: the client's id carries its name and
 * redirect URIs (nothing is stored, a restart forgets nothing), and the page where the user allows it shows where it returns to.
 * Requests and codes live in memory: requests {@value #REQUEST_SECONDS} seconds, codes {@value #CODE_SECONDS} seconds, one use.
 * Offered while the device login is ({@link ApiAccessService}).
 */
public interface AuthorizationCodeService {

    long REQUEST_SECONDS = 600;
    long CODE_SECONDS = 120;

    /** A registered client. */
    record Client(String clientId, String name, List<String> redirectUris) {
    }

    /** An authorization request waiting for the user, as the page that allows it shows it. */
    record Request(String id, String clientName, String redirectUri) {

        /** Where the client returns to, as the user should check it: the host of the redirect URI, or its scheme for an app's own. */
        public String returnsTo() {
            try {
                java.net.URI uri = java.net.URI.create(redirectUri);
                return uri.getHost() != null ? uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "") : uri.getScheme() + ":";
            } catch (IllegalArgumentException e) {
                return redirectUri;
            }
        }
    }

    /**
     * What the authorization request is answered with: the page where the user allows the client ({@code requestId}), or, with no
     * request, an address the browser is sent to ({@code errorRedirect}; the platform's service gives none).
     */
    record Started(String requestId, String errorRedirect) {
    }

    /**
     * Registers a client.
     *
     * @param name         what the user sees; the first redirect URI's host when blank
     * @param redirectUris {@code https}, {@code http} on the loopback address, or a scheme of the client's own (not a scheme a browser
     *                     runs, such as {@code javascript}); one to {@value ClientIds#MAX_REDIRECT_URIS}
     * @throws IllegalArgumentException when a redirect URI is not one a client may have
     */
    Client register(String name, List<String> redirectUris);

    /** The client of an id, null when the id is not one {@link #register} gave. */
    Client client(String clientId);

    /**
     * The authorization request of the browser ({@link com.github.enerccio.llm.commons.protocol.auth.AuthProtocol#AUTHORIZE}).
     *
     * @param issuer      the URL of the server as the browser reached it, which the redirect names ({@code iss}, RFC 9207)
     * @param redirectUri null when the client registered only one
     * @return the request to show to the user
     * @throws IllegalArgumentException when the client is unknown, the redirect URI is not one it registered, the response type is
     *                                  not {@code code} or the PKCE challenge is missing or weak: the browser is not sent to the
     *                                  client (anybody can make the id of a client for any address), the endpoint shows the message
     * @throws IllegalStateException    when the device login is turned off
     */
    Started start(String issuer, String clientId, String redirectUri, String responseType, String state, String codeChallenge,
                  String codeChallengeMethod) throws Exception;

    /** The waiting request of the id, null when none (unknown, expired, answered). */
    Request find(String requestId);

    /**
     * The current user allows the client: a code for it.
     *
     * @return the URL the browser goes to: the redirect URI with {@code code}, {@code state} and {@code iss}
     * @throws IllegalArgumentException when no request waits with the id
     * @throws SecurityException        when the user may not use the API
     */
    String approve(String requestId) throws Exception;

    /**
     * The user does not allow the client.
     *
     * @return the URL the browser goes to (the redirect URI with {@code error=access_denied}), null when no request waits with the id
     */
    String deny(String requestId);

    /**
     * The tokens for a code, once: the client, the redirect URI and the PKCE verifier must be those of the request.
     *
     * @return the tokens, null when the code is not valid ({@code invalid_grant})
     */
    ApiKeyService.Issued exchange(String code, String clientId, String redirectUri, String codeVerifier) throws Exception;

    /** The limits and the encoding of the ids of clients. */
    final class ClientIds {
        public static final int MAX_REDIRECT_URIS = 10;
        public static final int MAX_URI_LENGTH = 1000;
        public static final int MAX_NAME_LENGTH = 100;

        private ClientIds() {
        }
    }
}
