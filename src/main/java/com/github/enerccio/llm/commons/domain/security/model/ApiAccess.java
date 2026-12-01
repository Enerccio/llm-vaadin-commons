package com.github.enerccio.llm.commons.domain.security.model;

/**
 * What the administrator offers to the clients of the HTTP API (Administration → API access), kept in the application's settings
 * ({@code ApiAccessService}). Turning a method off stops its credentials working at once; they are not deleted, so turning it on
 * again brings them back. A client on the server's own machine (the local socket) works whatever is chosen here.
 *
 * @param tokens             keys the users make in their settings
 * @param oauth              the OAuth device login (and pairing a device by a QR code)
 * @param everyone           every user may use the API, not only administrators and users with the permission {@code API}
 * @param accessTokenMinutes how long an access token of a device or of a local client works (5 minutes to a week)
 * @param refreshTokenDays   how long a refresh token works (1 to 3650 days), then the device is approved again
 */
public record ApiAccess(boolean tokens, boolean oauth, boolean everyone, int accessTokenMinutes, int refreshTokenDays) {

    /** The defaults: keys on, the device login off, the API for administrators and users with the permission. */
    public static final ApiAccess DEFAULT = new ApiAccess(true, false, false, 60, 90);

    /** Keeps the limits within their ranges. */
    public ApiAccess {
        accessTokenMinutes = Math.clamp(accessTokenMinutes, 5, 7 * 24 * 60);
        refreshTokenDays = Math.clamp(refreshTokenDays, 1, 3650);
    }
}
