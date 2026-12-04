package com.github.enerccio.llm.commons.protocol.auth;

/**
 * The paths and names of the platform's login for clients: the OAuth 2.0 device authorization grant (RFC 8628) with refresh
 * tokens, the token of a client on the server's own machine ({@link #LOCAL}), the server's OAuth metadata (RFC 8414) and the
 * pairing link a screen shows as a QR code ({@link PairingLink}). The JSON Schemas in {@code llm-commons-protocol/schemas} (in this
 * JAR) are the source of truth; the records of this package follow them.
 * <p>
 * The tokens are sent as {@code Authorization: Bearer <token>}. Their text starts with the application's key prefix: {@code
 * <prefix>_} a token the user made, {@code <prefix>a_} an OAuth access token, {@code <prefix>r_} a refresh token, {@code <prefix>l_}
 * a local token. A client treats them as opaque.
 */
public final class AuthProtocol {

    /** The version of this part of the protocol ({@code major.minor}: a minor version only adds). */
    public static final String VERSION = "1.0";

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

    /** The grant type of a device (RFC 8628). */
    public static final String DEVICE_CODE_GRANT = "urn:ietf:params:oauth:grant-type:device_code";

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

    /** The form field of {@link #DEVICE_AUTHORIZATION} with the offer of a scanned {@link PairingLink}. */
    public static final String PAIRING_OFFER = "pairing_offer";

    private AuthProtocol() {
    }

    /** The page where the user approves a device, for the server reached at {@code baseUrl} (no slash at the end). */
    public static String verificationUri(String baseUrl) {
        return baseUrl + "/?" + VERIFICATION_PARAMETER;
    }
}
