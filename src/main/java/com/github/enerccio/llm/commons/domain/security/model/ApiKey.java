package com.github.enerccio.llm.commons.domain.security.model;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import java.util.Collection;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A bearer credential of the HTTP API ({@code Authorization: Bearer <start><prefix>_<secret>}, see {@code ApiKeyService.tokenStart(kind)}):
 * a key the user made, or what a client got ({@link #getKind()}): the access token and the refresh token of a device approved with
 * the OAuth device login (two rows, each the {@link #getPartner() partner} of the other), the access token of a client on the
 * server's own machine. The {@link #getOwner() owner} is the user the credential acts as. Its text is given out once; only the
 * {@link #getKeyPrefix() prefix} (to find it) and a SHA-256 hash of the whole text are stored. A revoked credential is deleted.
 * The kind, the client and the partner are extended attributes: the table is the same for every kind.
 */
@Entity
@Table(name = "api_keys")
public class ApiKey extends ExtendableEntity {

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, unique = true, length = 32)
    private String keyPrefix;

    @Column(nullable = false, length = 64)
    private String secretHash;

    /**
     * The {@link ApiScope}s by name, separated by commas.
     */
    @Transient
    @ExtendedAttribute
    private String scopes;

    /**
     * When the key stops working, null for never.
     */
    @Transient
    @ExtendedAttribute
    private Date expires;

    /**
     * When the key was last used, written at most once a minute.
     */
    @Transient
    @ExtendedAttribute
    private Date lastUsed;

    /** What the credential is; null (a key stored before there were kinds) is {@link ApiKeyKind#KEY}. */
    @Transient
    @ExtendedAttribute
    private ApiKeyKind kind;

    /** The {@code client_id} the client sent, null for a key. */
    @Transient
    @ExtendedAttribute
    private String clientId;

    /** The uuid of the other row of a device: the refresh token of an access token and the other way round; null for none. */
    @Transient
    @ExtendedAttribute
    private String partner;

    /** Of a refresh token: the hash of the text it had before it was last used, null when it was never used. */
    @Transient
    @ExtendedAttribute
    private String previousSecretHash;

    /** The name the user gave the key. */
    public String getName() {
        return name;
    }

    /** Sets the name of the key. */
    public void setName(String name) {
        this.name = name;
    }

    /** The part of the key that finds it (stored as it is). */
    public String getKeyPrefix() {
        return keyPrefix;
    }

    /** Sets the part of the key that finds it. */
    public void setKeyPrefix(String keyPrefix) {
        this.keyPrefix = keyPrefix;
    }

    /** The SHA-256 of the whole key, which checks it. */
    public String getSecretHash() {
        return secretHash;
    }

    /** Sets the SHA-256 of the whole key. */
    public void setSecretHash(String secretHash) {
        this.secretHash = secretHash;
    }

    /**
     * What the key was given (names that are no scope any more are left out).
     */
    public Set<ApiScope> getScopes() {
        Set<ApiScope> set = new LinkedHashSet<>();
        if (scopes != null) {
            for (String name : scopes.split(",")) {
                // a scope of another version or of an extension that is not loaded grants nothing
                ApiScope scope = ApiScopes.find(name.trim());
                if (scope != null) {
                    set.add(scope);
                }
            }
        }
        return set;
    }

    /** The stored names of the scopes, also those no registered scope has now. */
    public Set<String> getScopeNames() {
        Set<String> names = new LinkedHashSet<>();
        if (scopes != null) {
            for (String name : scopes.split(",")) {
                if (!name.isBlank()) {
                    names.add(name.trim());
                }
            }
        }
        return names;
    }

    /** Sets the value of {@link #getScopes()}. */
    public void setScopes(Collection<? extends ApiScope> scopes) {
        this.scopes = ApiScope.normalized(scopes).stream().map(ApiScope::name).collect(Collectors.joining(","));
    }

    /** When the key stops working, {@code null} for never. */
    public Date getExpires() {
        return expires;
    }

    /** Sets when the key stops working. */
    public void setExpires(Date expires) {
        this.expires = expires;
    }

    /** When the key was last used, written at most once a minute. */
    public Date getLastUsed() {
        return lastUsed;
    }

    /** Sets when the key was last used. */
    public void setLastUsed(Date lastUsed) {
        this.lastUsed = lastUsed;
    }

    /** Whether the key has expired at the time {@code now} (milliseconds). */
    public boolean isExpired(long now) {
        return expires != null && expires.getTime() <= now;
    }

    /** What the credential is, {@link ApiKeyKind#KEY} for one stored before there were kinds. */
    public ApiKeyKind getKind() {
        return kind == null ? ApiKeyKind.KEY : kind;
    }

    /** Sets what the credential is. */
    public void setKind(ApiKeyKind kind) {
        this.kind = kind;
    }

    /** The {@code client_id} the client sent, null for a key. */
    public String getClientId() {
        return clientId;
    }

    /** Sets the {@code client_id} of the client. */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    /** The uuid of the other row of an OAuth device, null for none. */
    public String getPartner() {
        return partner;
    }

    /** Sets the uuid of the other row of an OAuth device. */
    public void setPartner(String partner) {
        this.partner = partner;
    }

    /**
     * Of a refresh token: the SHA-256 of the text it had before it was last used, null when it was never used. A refresh token keeps
     * its prefix when it gets a new text, so the text before finds the row and is told from an unknown one.
     */
    public String getPreviousSecretHash() {
        return previousSecretHash;
    }

    /** Sets the SHA-256 of the text a refresh token had before it was last used. */
    public void setPreviousSecretHash(String previousSecretHash) {
        this.previousSecretHash = previousSecretHash;
    }
}
