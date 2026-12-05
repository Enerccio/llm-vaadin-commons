package com.github.enerccio.llm.commons.protocol.auth;

/**
 * The paths and names of the platform's login for clients: the OAuth 2.0 device authorization grant (RFC 8628) with refresh
 * tokens, the authorization code grant with PKCE for clients that open a browser (OAuth 2.1: {@link #AUTHORIZE}, with the dynamic
 * registration of clients, RFC 7591, {@link #REGISTER}, as MCP clients use it), the token of a client on the server's own machine
 * ({@link #LOCAL}), the server's OAuth metadata (RFC 8414), the metadata of the API as a protected resource (RFC 9728) and the
 * pairing link a screen shows as a QR code ({@link PairingLink}). The JSON Schemas in {@code llm-commons-protocol/schemas} (in this
 * JAR) are the source of truth; the records of this package follow them.
 * <p>
 * The tokens are sent as {@code Authorization: Bearer <token>}. Their text starts with the application's key prefix: {@code
 * <prefix>_} a token the user made, {@code <prefix>a_} an OAuth access token, {@code <prefix>r_} a refresh token, {@code <prefix>l_}
 * a local token. A client treats them as opaque.
 */
public final class AuthProtocol {

    /** The version of this part of the protocol ({@code major.minor}: a minor version only adds). */
    public static final String VERSION = "1.1";

    /** The OAuth 2.0 endpoints (device authorization grant, RFC 8628, and refresh tokens). */
    public static final String OAUTH = "/oauth";

    /** {@code POST}, a form with {@code client_id}, {@code client_name} and {@code pairing_offer}: a {@link DeviceAuthorization}. */
    public static final String DEVICE_AUTHORIZATION = OAUTH + "/device_authorization";

    /**
     * {@code POST}, a form with {@code grant_type} {@link #DEVICE_CODE_GRANT} and {@code device_code}, {@link #REFRESH_TOKEN_GRANT}
     * and {@code refresh_token}, or {@link #PASSWORD_GRANT} with {@code username}, {@code password}, {@code client_id} and
     * {@code client_name}: a {@link TokenResponse}, or an {@link OAuthError} with status 400 (403 for a user who may not use the API).
     */
    public static final String TOKEN = OAUTH + "/token";

    /**
     * The token of a client on the server's own machine: {@code POST} (a form with {@code client_id} and {@code client_name}) over
     * the server's local socket (a Unix domain socket in the data folder, which the desktop app opens) gives a {@link LocalToken}
     * with no key and no login, the socket being the proof that the caller is on the machine and may read the data folder. A call
     * that did not arrive on that socket is answered as an unknown path (404).
     */
    public static final String LOCAL = OAUTH + "/local";

    /** The OAuth metadata of the server (RFC 8414), {@link OAuthMetadata}; 404 while OAuth is not offered. */
    public static final String OAUTH_METADATA = "/.well-known/oauth-authorization-server";

    /**
     * The metadata of the HTTP API as a protected resource (RFC 9728), {@link ProtectedResourceMetadata}: the server that issues its
     * tokens. Also answered under this path followed by the path of the resource ({@code /.well-known/oauth-protected-resource/api/v1/mcp}).
     * A call of the API without a valid token is answered 401 with {@code WWW-Authenticate: Bearer resource_metadata="<this URL>"}
     * while OAuth is offered. 404 while it is not.
     */
    public static final String PROTECTED_RESOURCE_METADATA = "/.well-known/oauth-protected-resource";

    /**
     * {@code GET}, the authorization request of the authorization code grant (RFC 6749, 4.1, with PKCE, RFC 7636, {@code S256} only):
     * {@code response_type=code}, {@code client_id} (from {@link #REGISTER}), {@code redirect_uri}, {@code code_challenge},
     * {@code code_challenge_method=S256}, {@code state}. The server sends the browser to the page where the user logs in and allows the
     * client ({@code <server>/?authorize=<request>}), which then returns to {@code redirect_uri} with {@code code} and {@code state},
     * or with {@code error=access_denied}. An unknown client or a redirect URI it did not register is answered with an error page and
     * never redirected.
     */
    public static final String AUTHORIZE = OAUTH + "/authorize";

    /**
     * {@code POST}, a JSON body (RFC 7591): {@code client_name} and {@code redirect_uris} ({@code https}, {@code http} on the loopback
     * address, or a scheme of the client's own); answers 201 with a {@link ClientRegistration}. Clients are public: no secret, PKCE
     * instead. Anyone may register, so the page where the user allows a client shows where it returns to.
     */
    public static final String REGISTER = OAUTH + "/register";

    /** The grant type of a device (RFC 8628). */
    public static final String DEVICE_CODE_GRANT = "urn:ietf:params:oauth:grant-type:device_code";

    /**
     * The grant type of the authorization code (RFC 6749, 4.1.3): {@code code}, {@code redirect_uri}, {@code client_id} and the PKCE
     * {@code code_verifier}.
     */
    public static final String AUTHORIZATION_CODE_GRANT = "authorization_code";

    /** The grant type of a refresh (RFC 6749, 6). */
    public static final String REFRESH_TOKEN_GRANT = "refresh_token";

    /**
     * The grant type of a client that logs in with the user's login and password (RFC 6749, 4.3), for the application's own apps
     * whose users have no browser at hand to approve a device: the same pair of tokens as a device gets, offered while the device
     * login is, throttled and locked out as the login page is.
     */
    public static final String PASSWORD_GRANT = "password";

    /**
     * The query parameter of the page where the user approves a device: {@code <server>/?device} (the user types the code) or
     * {@code <server>/?device=<user code>} ({@link DeviceAuthorization#verificationUriComplete()}).
     */
    public static final String VERIFICATION_PARAMETER = "device";

    /** The query parameter of the page where the user allows a client of the authorization code grant: {@code <server>/?authorize=<request>}. */
    public static final String AUTHORIZATION_PARAMETER = "authorize";

    /** The form field of {@link #DEVICE_AUTHORIZATION} with the offer of a scanned {@link PairingLink}. */
    public static final String PAIRING_OFFER = "pairing_offer";

    private AuthProtocol() {
    }

    /** The page where the user allows the client of an authorization request, for the server reached at {@code baseUrl}. */
    public static String authorizationUri(String baseUrl, String request) {
        return baseUrl + "/?" + AUTHORIZATION_PARAMETER + "=" + request;
    }

    /** The page where the user approves a device, for the server reached at {@code baseUrl} (no slash at the end). */
    public static String verificationUri(String baseUrl) {
        return baseUrl + "/?" + VERIFICATION_PARAMETER;
    }
}
