package com.github.enerccio.llm.commons.domain.security.model;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;

import java.util.Collection;
import java.util.Date;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A bearer key of the HTTP API ({@code Authorization: Bearer <start>_<prefix>_<secret>}, see {@code ApiKeyService.tokenStart()}). The {@link #getOwner() owner} is the user the
 * key acts as. The key itself is shown once when it is created; only the {@link #getKeyPrefix() prefix} (to find it) and a SHA-256
 * hash of the whole key are stored. A revoked key is deleted.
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
        EnumSet<ApiScope> set = EnumSet.noneOf(ApiScope.class);
        if (scopes != null) {
            for (String name : scopes.split(",")) {
                try {
                    set.add(ApiScope.valueOf(name.trim()));
                } catch (IllegalArgumentException e) {
                    // a scope of another version
                }
            }
        }
        return set;
    }

    /** Sets the value of {@link #getScopes()}. */
    public void setScopes(Collection<ApiScope> scopes) {
        this.scopes = ApiScope.normalized(scopes).stream().map(Enum::name).collect(Collectors.joining(","));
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
}
