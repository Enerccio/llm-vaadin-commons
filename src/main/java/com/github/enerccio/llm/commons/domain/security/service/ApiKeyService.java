package com.github.enerccio.llm.commons.domain.security.service;

import com.github.enerccio.llm.commons.api.ApiCallOrigin;
import com.github.enerccio.llm.commons.domain.security.model.ApiKey;
import com.github.enerccio.llm.commons.domain.security.model.ApiKeyKind;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.repository.ApiKeyRepository;
import com.github.enerccio.llm.commons.domain.service.ExtendableService;
import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;

import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * The bearer credentials of the HTTP API ({@link ApiKey}): the keys a user makes in their settings, the tokens of the devices they
 * approved with the OAuth device login ({@link #issueDevice}, {@link #refresh}) and the tokens of clients on the server's own machine
 * ({@link #issueLocal}). A user may have them when they are an administrator, have the permission {@code API}, or the administrator
 * opened the API to everyone ({@link #mayUseApi}); a credential of a user who loses that stops working, as does one of a kind the
 * administrator turned off ({@link ApiAccessService}). The text is {@link #tokenStart(ApiKeyKind)}{@code <prefix>_<secret>}: it is
 * given out once, and only the prefix and a SHA-256 hash of the text are stored. {@link #findAllForUser()} lists the credentials of
 * the current user, the refresh tokens included ({@link #findClientsForUser()} lists the clients).
 */
public interface ApiKeyService extends ExtendableService<ApiKey, ApiKeyRepository> {

    /**
     * What every key the user makes starts with: the application's
     * {@link com.github.enerccio.llm.commons.utils.BuildInfo#getApiKeyPrefix()} and {@code _}.
     */
    static String tokenStart() {
        return tokenStart(ApiKeyKind.KEY);
    }

    /** What every credential of the kind starts with: the application's key prefix, the kind's marker and {@code _}. */
    static String tokenStart(ApiKeyKind kind) {
        return com.github.enerccio.llm.commons.utils.BuildInfo.current().getApiKeyPrefix() + kind.marker() + "_";
    }

    /**
     * How many keys a user can have at once.
     */
    int MAX_KEYS_PER_USER = 25;

    /**
     * How many clients (devices and local clients) a user can have at once. A device whose refresh token expired is deleted when
     * the user's next client gets its tokens, so it takes no place.
     */
    int MAX_CLIENTS_PER_USER = 25;

    /**
     * A new key and the text of it, which is not stored anywhere: show it to the user once.
     */
    record CreatedKey(ApiKey key, String token) {
    }

    /**
     * The tokens a client got.
     *
     * @param key              the access token's row
     * @param accessToken      the text of the access token
     * @param refreshToken     the text of the refresh token, null for a local client
     * @param expiresInSeconds how long the access token works
     */
    record Issued(ApiKey key, String accessToken, String refreshToken, long expiresInSeconds) {
    }

    /**
     * Who called the API.
     *
     * @param key    the credential, null for a call without one (no auth)
     * @param user   the owner of the credential, loaded from the database
     * @param scopes what the call may do now: the scopes of a key without the administration ones while the owner is not an
     *               administrator; the {@link com.github.enerccio.llm.commons.domain.security.model.ApiScopes#deviceScopes()} of a
     *               client or of a call without credentials
     * @param method how it was authenticated: {@link AuthMethod#TOKEN} a key, {@link AuthMethod#OAUTH} a device or a local client,
     *               {@link AuthMethod#NONE} no credentials
     */
    record Principal(ApiKey key, User user, Set<ApiScope> scopes, AuthMethod method) {

        /** The principal of a key. */
        public Principal(ApiKey key, User user, Set<ApiScope> scopes) {
            this(key, user, scopes, key == null ? AuthMethod.NONE : key.getKind().isClient() ? AuthMethod.OAUTH : AuthMethod.TOKEN);
        }

        /** Whether the call may do what the scope allows. */
        public boolean has(ApiScope scope) {
            return scopes.contains(scope);
        }
    }

    /**
     * Whether the user may have credentials: an administrator, a user with the permission {@code API}, or anyone when the
     * administrator opened the API to everyone.
     *
     * @param user may be the session's proxy of the user
     */
    boolean mayUseApi(User user) throws Exception;

    /**
     * Creates a key of the current user.
     *
     * @param scopes  what the key may do, any combination, at least one ({@link ApiScope#WRITE} brings {@link ApiScope#READ})
     * @param expires when the key stops working, null for never
     * @throws SecurityException        when the user may not use the API, or asks for an administration scope and is not an
     *                                  administrator
     * @throws IllegalStateException    when the administrator turned keys off
     * @throws IllegalArgumentException when no scope is given, the name is blank or too long, the expiry is in the past, or the user
     *                                  has {@link #MAX_KEYS_PER_USER} keys already
     */
    CreatedKey create(String name, Collection<? extends ApiScope> scopes, Date expires) throws Exception;

    /**
     * Changes the name, the scopes and the expiry of a key of the current user; the text of the key stays the same.
     *
     * @param scopes  as for {@link #create}; an administration scope the key does not have yet needs an administrator
     * @param expires when the key stops working, null for never; a time in the past only when it is the key's own expiry (an
     *                expired key keeps it while its name or scopes change)
     * @return the saved key
     * @throws SecurityException        when the user may not use the API, or adds an administration scope and is not an administrator
     * @throws IllegalArgumentException when the key is not the user's or not a key (a client's token), no scope is given, the name is
     *                                  blank or too long, or the expiry is a new one in the past
     */
    ApiKey update(String uuid, String name, Collection<? extends ApiScope> scopes, Date expires) throws Exception;

    /**
     * The tokens of a device the current user approved with the OAuth device login: an access token and a refresh token.
     *
     * @param name     the name of the device as it said it
     * @param clientId the {@code client_id} it sent
     * @throws SecurityException        when the user may not use the API
     * @throws IllegalStateException    when the administrator turned the device login off
     * @throws IllegalArgumentException when the user has {@link #MAX_CLIENTS_PER_USER} clients already
     */
    Issued issueDevice(String name, String clientId) throws Exception;

    /**
     * The access token of a client on the server's own machine for the current user, who is known by the local socket and not by a
     * login. The same {@code clientId} gets a new token in place of the old one (which stops working), so a client has one entry in
     * the user's list; there is no refresh token. Works whatever the administrator offers to other clients.
     *
     * @param clientId the {@code client_id} it sent, blank for the application's id
     */
    Issued issueLocal(String name, String clientId) throws Exception;

    /**
     * A new pair of tokens for a refresh token; the old pair stops working. Needs no current user. A refresh token is used once:
     * when the one before the device's current one is sent again, somebody else holds the device's tokens too, so the device is
     * deleted (both rows) and logs in again.
     *
     * @return null when the refresh token is not valid (unknown, revoked, expired, used before, its owner may not use the API, the
     * device login turned off)
     */
    Issued refresh(String refreshToken) throws Exception;

    /**
     * The keys and the clients of the current user, without the refresh tokens (they are part of their device), newest first.
     */
    List<ApiKey> findClientsForUser() throws Exception;

    /**
     * Revokes (deletes) a credential of the current user, a device with both its tokens; an administrator may revoke the credential
     * of anyone.
     *
     * @return whether a credential was revoked
     */
    boolean revoke(String uuid) throws Exception;

    /**
     * The caller of a credential, null when it is not valid: unknown, revoked, expired, a refresh token, of a kind the administrator
     * turned off, its owner deleted or no longer allowed to use the API. Needs no current user. Marks it used (at most once a minute).
     *
     * @param token the text of the credential, as sent after {@code Bearer} in the {@code Authorization} header
     */
    Principal authenticate(String token) throws Exception;

    /**
     * The caller of a call with this {@code Authorization} header: a bearer credential ({@link #authenticate}), or, for a call without
     * the header when the configuration lets calls without credentials in, the {@link ApiAccessService#localUser()} with the device
     * scopes ({@link AuthMethod#NONE}). A credential that is sent must be valid, also when no auth is on.
     *
     * @param authorization the header, null for none
     * @return null when the call has no valid credentials
     */
    Principal authenticateHeader(String authorization) throws Exception;

    /**
     * {@link #authenticateHeader(String)} for a call that came over HTTP: a call without credentials is let in by no auth only when
     * it is the server's own ({@link ApiCallOrigin#isOwn}), so a page of another site in a browser on the same machine is not the
     * local user. A call with a credential is not judged by where it came from.
     *
     * @param authorization the header, null for none
     * @param origin        where the call came from, null for a call made inside the server
     * @return null when the call has no valid credentials
     */
    default Principal authenticateHeader(String authorization, ApiCallOrigin origin) throws Exception {
        return authorization == null && origin != null && !origin.localSocket() ? null : authenticateHeader(authorization);
    }
}
