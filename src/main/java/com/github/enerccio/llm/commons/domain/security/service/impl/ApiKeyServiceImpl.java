package com.github.enerccio.llm.commons.domain.security.service.impl;

import com.github.enerccio.llm.commons.api.ApiCallOrigin;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.model.ApiKey;
import com.github.enerccio.llm.commons.domain.security.model.ApiKeyKind;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.ApiScopes;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.repository.ApiKeyRepository;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.PermissionService;
import com.github.enerccio.llm.commons.domain.service.impl.ExtendableServiceImpl;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The credentials of the API: creating keys and issuing the tokens of clients (the text is given out once, only a hash is stored),
 * checking a text and its scopes, and the limits of a user's credentials.
 */
public class ApiKeyServiceImpl extends ExtendableServiceImpl<ApiKey, ApiKeyRepository> implements ApiKeyService {

    static final int MAX_NAME_LENGTH = 100;
    private static final int PREFIX_LENGTH = 12;
    private static final int SECRET_BYTES = 32;
    private static final long LAST_USED_RESOLUTION_MS = 60_000L;
    private static final String PREFIX_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";

    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired
    private AdminGuard adminGuard;

    @Autowired
    @Lazy
    private PermissionService permissionService;

    /** Optional: without it keys are offered, the device login is not, and there is no no auth. */
    @Autowired(required = false)
    @Lazy
    private ApiAccessService apiAccessService;

    private ApiAccess access() throws Exception {
        return apiAccessService == null ? ApiAccess.DEFAULT : apiAccessService.get();
    }

    @Override
    @CommonTxReadOnly
    public boolean mayUseApi(User user) throws Exception {
        User loaded = user == null || user.getId() == null ? null : userService.find(user.getId());
        return mayUse(loaded, access());
    }

    private boolean mayUse(User loaded, ApiAccess access) throws Exception {
        if (loaded == null || loaded.isDeleted()) {
            return false;
        }
        return loaded.isAdmin() || access.everyone() || permissionService.checkPermissions(loaded, PermissionType.API);
    }

    @Override
    @CommonTx
    public CreatedKey create(String name, Collection<? extends ApiScope> scopes, Date expires) throws Exception {
        if (!mayUseApi(currentUser)) {
            throw new SecurityException("The user may not use the API");
        }
        if (!access().tokens()) {
            throw new IllegalStateException("Keys are turned off");
        }
        Set<ApiScope> given = ApiScope.normalized(scopes);
        if (given.isEmpty()) {
            throw new IllegalArgumentException("The key needs at least one scope");
        }
        if (given.stream().anyMatch(ApiScope::isAdministration)) {
            adminGuard.requireAdmin();
        }
        String trimmed = checkedName(name);
        if (expires != null && expires.getTime() <= System.currentTimeMillis()) {
            throw new IllegalArgumentException("The key would be expired already");
        }
        if (count(false) >= MAX_KEYS_PER_USER) {
            throw new IllegalArgumentException("A user can have at most " + MAX_KEYS_PER_USER + " keys");
        }

        ApiKey key = new ApiKey();
        key.setKind(ApiKeyKind.KEY);
        key.setName(trimmed);
        String token = assign(key, ApiKeyKind.KEY);
        key.setScopes(given);
        key.setExpires(expires);
        return new CreatedKey(save(key), token);
    }

    @Override
    @CommonTx
    public ApiKey update(String uuid, String name, Collection<? extends ApiScope> scopes, Date expires) throws Exception {
        if (!mayUseApi(currentUser)) {
            throw new SecurityException("The user may not use the API");
        }
        ApiKey key = StringUtils.isBlank(uuid) ? null : findForUser(uuid);
        if (key == null || key.isDeleted() || key.getKind() != ApiKeyKind.KEY) {
            throw new IllegalArgumentException("No such key");
        }
        Set<ApiScope> given = ApiScope.normalized(scopes);
        if (given.isEmpty()) {
            throw new IllegalArgumentException("The key needs at least one scope");
        }
        Set<ApiScope> had = key.getScopes();
        if (given.stream().anyMatch(scope -> scope.isAdministration() && !had.contains(scope))) {
            adminGuard.requireAdmin();
        }
        String trimmed = checkedName(name);
        if (expires != null && expires.getTime() <= System.currentTimeMillis()
                && (key.getExpires() == null || key.getExpires().getTime() != expires.getTime())) {
            throw new IllegalArgumentException("The key would be expired already");
        }
        key.setName(trimmed);
        key.setScopes(given);
        key.setExpires(expires);
        return save(key);
    }

    @Override
    @CommonTx
    public Issued issueDevice(String name, String clientId) throws Exception {
        if (!mayUseApi(currentUser)) {
            throw new SecurityException("The user may not use the API");
        }
        ApiAccess access = access();
        if (!access.oauth()) {
            throw new IllegalStateException("The device login is turned off");
        }
        forgetExpiredDevices();
        if (count(true) >= MAX_CLIENTS_PER_USER) {
            throw new IllegalArgumentException("A user can have at most " + MAX_CLIENTS_PER_USER + " devices");
        }
        String deviceName = StringUtils.abbreviate(StringUtils.defaultIfBlank(StringUtils.strip(name), "Device"), MAX_NAME_LENGTH);
        String client = StringUtils.abbreviate(StringUtils.defaultIfBlank(StringUtils.strip(clientId), deviceName), MAX_NAME_LENGTH);
        ApiKey accessKey = new ApiKey();
        accessKey.setKind(ApiKeyKind.OAUTH);
        accessKey.setName(deviceName);
        accessKey.setClientId(client);
        ApiKey refreshKey = new ApiKey();
        refreshKey.setKind(ApiKeyKind.REFRESH);
        refreshKey.setName(deviceName);
        refreshKey.setClientId(client);
        return rotate(accessKey, refreshKey, access);
    }

    @Override
    @CommonTx
    public Issued issueLocal(String name, String clientId) throws Exception {
        String client = StringUtils.abbreviate(StringUtils.defaultIfBlank(StringUtils.strip(clientId), BuildInfo.current().getId()),
                MAX_NAME_LENGTH);
        ApiKey key = findAllForUser().stream()
                .filter(k -> !k.isDeleted() && k.getKind() == ApiKeyKind.LOCAL && client.equals(k.getClientId()))
                .findFirst().orElse(null);
        if (key == null) {
            forgetExpiredDevices();
            if (count(true) >= MAX_CLIENTS_PER_USER) {
                throw new IllegalArgumentException("A user can have at most " + MAX_CLIENTS_PER_USER + " devices");
            }
            key = new ApiKey();
            key.setKind(ApiKeyKind.LOCAL);
            key.setClientId(client);
        }
        key.setName(StringUtils.abbreviate(StringUtils.defaultIfBlank(StringUtils.strip(name), client), MAX_NAME_LENGTH));
        long now = System.currentTimeMillis();
        long expiresIn = access().accessTokenMinutes() * 60L;
        String text = assign(key, ApiKeyKind.LOCAL);
        key.setExpires(new Date(now + expiresIn * 1000));
        key.setLastUsed(new Date(now));
        return new Issued(save(key), text, null, expiresIn);
    }

    @Override
    @CommonTx
    public Issued refresh(String refreshToken) throws Exception {
        ApiAccess access = access();
        String prefix = prefixOf(refreshToken, ApiKeyService.tokenStart(ApiKeyKind.REFRESH));
        if (!access.oauth() || prefix == null) {
            return null;
        }
        ApiKey refreshKey = getRepository().findByPrefix(prefix);
        if (refreshKey == null || refreshKey.isDeleted() || refreshKey.getKind() != ApiKeyKind.REFRESH) {
            return null;
        }
        if (!matches(refreshToken, refreshKey.getSecretHash())) {
            if (matches(refreshToken, refreshKey.getPreviousSecretHash())) {
                // the text before the last use, sent again: two hold the device's tokens, so the device is logged out
                forgetDevice(refreshKey);
            }
            return null;
        }
        if (refreshKey.isExpired(System.currentTimeMillis())) {
            return null;
        }
        User owner = owner(refreshKey);
        if (!mayUse(owner, access)) {
            return null;
        }
        Long partnerId = refreshKey.getPartner() == null ? null : find(refreshKey.getPartner());
        ApiKey accessKey = partnerId == null ? null : find(partnerId);
        if (accessKey == null || accessKey.isDeleted() || accessKey.getKind() != ApiKeyKind.OAUTH) {
            return null;
        }
        return rotate(accessKey, refreshKey, access);
    }

    /**
     * New texts for both tokens of a device (the old ones stop working), stored; the rows are new ones or those of the device.
     */
    private Issued rotate(ApiKey accessKey, ApiKey refreshKey, ApiAccess access) throws Exception {
        long now = System.currentTimeMillis();
        long expiresIn = access.accessTokenMinutes() * 60L;
        String accessText = assign(accessKey, ApiKeyKind.OAUTH);
        // a refresh token keeps its prefix, so its text before this one still finds the row (refresh)
        refreshKey.setPreviousSecretHash(refreshKey.getSecretHash());
        String refreshText = assign(refreshKey, ApiKeyKind.REFRESH);
        accessKey.setExpires(new Date(now + expiresIn * 1000));
        accessKey.setLastUsed(new Date(now));
        refreshKey.setExpires(new Date(now + access.refreshTokenDays() * 24L * 3600 * 1000));
        if (accessKey.getId() == null) {
            accessKey = save(accessKey);
            refreshKey.setPartner(accessKey.getUuid());
            refreshKey = save(refreshKey);
            accessKey.setPartner(refreshKey.getUuid());
        } else {
            // a refresh has no current user: the rows keep their owner
            refreshKey = saveWithoutModificationOrOwnerCheck(refreshKey);
        }
        accessKey = accessKey.getOwner() != null && currentUser != null && currentUser.getId() != null
                ? save(accessKey) : saveWithoutModificationOrOwnerCheck(accessKey);
        return new Issued(accessKey, accessText, refreshText, expiresIn);
    }

    @Override
    @CommonTxReadOnly
    public List<ApiKey> findClientsForUser() throws Exception {
        List<ApiKey> keys = new ArrayList<>(findAllForUser());
        keys.removeIf(key -> key.isDeleted() || key.getKind() == ApiKeyKind.REFRESH);
        keys.sort(Comparator.comparing(ApiKey::getCreation, Comparator.nullsLast(Comparator.reverseOrder())));
        return keys;
    }

    @Override
    @CommonTx
    public boolean revoke(String uuid) throws Exception {
        ApiKey key = findForUser(uuid);
        if (key == null && adminGuard.isAdmin()) {
            Long id = StringUtils.isBlank(uuid) ? null : find(uuid);
            key = id == null ? null : find(id);
        }
        if (key == null || key.isDeleted()) {
            return false;
        }
        if (key.getPartner() != null) {
            Long partnerId = find(key.getPartner());
            ApiKey partner = partnerId == null ? null : find(partnerId);
            if (partner != null && !partner.isDeleted()) {
                delete(partner, false);
            }
        }
        delete(key, false);
        return true;
    }

    @Override
    @CommonTx
    public Principal authenticate(String token) throws Exception {
        ApiKeyKind kind = kindOf(token);
        if (kind == null || kind == ApiKeyKind.REFRESH) {
            return null;
        }
        ApiAccess access = access();
        // a local token is the machine's own: the administrator's offer to other clients does not turn it off
        if (kind == ApiKeyKind.KEY && !access.tokens() || kind == ApiKeyKind.OAUTH && !access.oauth()) {
            return null;
        }
        String prefix = prefixOf(token, ApiKeyService.tokenStart(kind));
        if (prefix == null) {
            return null;
        }
        ApiKey key = getRepository().findByPrefix(prefix);
        if (key == null || key.isDeleted() || key.getKind() != kind || !matches(token, key.getSecretHash())) {
            return null;
        }
        long now = System.currentTimeMillis();
        if (key.isExpired(now) || key.getOwner() == null) {
            return null;
        }
        User owner = owner(key);
        if (!mayUse(owner, access)) {
            return null;
        }
        Set<ApiScope> scopes;
        if (kind == ApiKeyKind.KEY) {
            scopes = new LinkedHashSet<>(key.getScopes());
            if (!owner.isAdmin()) {
                scopes.removeIf(ApiScope::isAdministration);
            }
        } else {
            scopes = ApiScopes.deviceScopes();
        }
        if (key.getLastUsed() == null || now - key.getLastUsed().getTime() >= LAST_USED_RESOLUTION_MS) {
            key.setLastUsed(new Date(now));
            // bookkeeping of the application: the thread's user (if any) need not be the key's owner
            key = saveWithoutModificationOrOwnerCheck(key);
        }
        return new Principal(key, owner, ApiScopes.sorted(scopes), kind == ApiKeyKind.KEY ? AuthMethod.TOKEN : AuthMethod.OAUTH);
    }

    @Override
    @CommonTx
    public Principal authenticateHeader(String authorization) throws Exception {
        return authenticateHeader(authorization, null);
    }

    @Override
    @CommonTx
    public Principal authenticateHeader(String authorization, ApiCallOrigin origin) throws Exception {
        if (authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return authenticate(authorization.substring(7).strip());
        }
        if (authorization != null || apiAccessService == null || !apiAccessService.configuration().isNoAuth()) {
            return null;
        }
        if (origin != null && !origin.isOwn(apiAccessService.configuration())) {
            return null;
        }
        User user = apiAccessService.localUser();
        return user == null ? null : new Principal(null, user, ApiScopes.deviceScopes(), AuthMethod.NONE);
    }

    private User owner(ApiKey key) throws Exception {
        if (key.getOwner() == null) {
            return null;
        }
        User owner = userService.find(key.getOwner().getId());
        return owner == null || owner.isDeleted() ? null : owner;
    }

    /** Deletes both rows of the device of a refresh token, whoever the thread's user is. */
    private void forgetDevice(ApiKey refreshKey) throws Exception {
        Long partnerId = refreshKey.getPartner() == null ? null : find(refreshKey.getPartner());
        ApiKey partner = partnerId == null ? null : find(partnerId);
        if (partner != null && !partner.isDeleted()) {
            delete(partner, false);
        }
        delete(refreshKey, false);
    }

    /**
     * Deletes the current user's devices whose refresh token expired (both rows): such a device can only log in again, which makes
     * a new one, so it would only take a place of the {@link #MAX_CLIENTS_PER_USER}.
     */
    private void forgetExpiredDevices() throws Exception {
        long now = System.currentTimeMillis();
        for (ApiKey refreshKey : new ArrayList<>(findAllForUser())) {
            if (refreshKey.isDeleted() || refreshKey.getKind() != ApiKeyKind.REFRESH || !refreshKey.isExpired(now)) {
                continue;
            }
            forgetDevice(refreshKey);
        }
    }

    /** The current user's keys ({@code clients} false) or clients (devices and local clients, a device counted once). */
    private long count(boolean clients) throws Exception {
        return findAllForUser().stream()
                .filter(key -> !key.isDeleted() && key.getKind() != ApiKeyKind.REFRESH && key.getKind().isClient() == clients).count();
    }

    private static String checkedName(String name) {
        String trimmed = StringUtils.trimToEmpty(name);
        if (trimmed.isEmpty() || trimmed.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("The name of the key must have 1 to " + MAX_NAME_LENGTH + " characters");
        }
        return trimmed;
    }

    /**
     * Gives the row a new secret of the kind and a new prefix (a refresh token that has one keeps it); the text, which is not
     * stored.
     */
    private String assign(ApiKey key, ApiKeyKind kind) throws Exception {
        String prefix = kind == ApiKeyKind.REFRESH ? key.getKeyPrefix() : null;
        if (prefix == null) {
            prefix = randomPrefix();
            while (getRepository().findByPrefix(prefix) != null) {
                prefix = randomPrefix();
            }
        }
        byte[] secret = new byte[SECRET_BYTES];
        RANDOM.nextBytes(secret);
        String text = ApiKeyService.tokenStart(kind) + prefix + "_" + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        key.setKeyPrefix(prefix);
        key.setSecretHash(hash(text));
        return text;
    }

    /** The kind whose start the text has, null for none. */
    static ApiKeyKind kindOf(String token) {
        if (token == null) {
            return null;
        }
        for (ApiKeyKind kind : ApiKeyKind.values()) {
            if (token.startsWith(ApiKeyService.tokenStart(kind))) {
                return kind;
            }
        }
        return null;
    }

    /**
     * The prefix of a key of the form {@code <start>_<prefix>_<secret>}, null when the text does not have that form.
     */
    static String prefixOf(String token) {
        return prefixOf(token, ApiKeyService.tokenStart());
    }

    /**
     * The prefix of a text of the form {@code <start><prefix>_<secret>}, null when the text does not have that form.
     */
    static String prefixOf(String token, String start) {
        if (token == null || !token.startsWith(start) || token.length() > 200) {
            return null;
        }
        String rest = token.substring(start.length());
        int separator = rest.indexOf('_');
        if (separator != PREFIX_LENGTH || rest.length() == separator + 1) {
            return null;
        }
        String prefix = rest.substring(0, separator);
        for (int i = 0; i < prefix.length(); i++) {
            if (PREFIX_ALPHABET.indexOf(prefix.charAt(i)) < 0) {
                return null;
            }
        }
        return prefix;
    }

    private static String randomPrefix() {
        StringBuilder sb = new StringBuilder(PREFIX_LENGTH);
        for (int i = 0; i < PREFIX_LENGTH; i++) {
            sb.append(PREFIX_ALPHABET.charAt(RANDOM.nextInt(PREFIX_ALPHABET.length())));
        }
        return sb.toString();
    }

    private static boolean matches(String text, String storedHash) {
        return storedHash != null
                && MessageDigest.isEqual(hash(text).getBytes(StandardCharsets.US_ASCII), storedHash.getBytes(StandardCharsets.US_ASCII));
    }

    /**
     * SHA-256 of the whole key as lowercase hex. The key has 256 random bits, so a slow password hash would add nothing.
     */
    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
