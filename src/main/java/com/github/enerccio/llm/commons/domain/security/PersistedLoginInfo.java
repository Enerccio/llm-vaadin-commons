package com.github.enerccio.llm.commons.domain.security;

/**
 * A saved login ("remember me") of a user: the identifier and the hashed secret of its cookie, when it was made and last used. Stored in
 * the user's {@code savedLogins}.
 */
public class PersistedLoginInfo {

    private String identifier;
    private String hashedSecret;
    private transient String plainSecret;
    private Long create;
    private Long lastAccess;

    /** The identifier of the saved login, in its cookie. */
    public String getIdentifier() {
        return identifier;
    }

    /** Sets the identifier of the saved login. */
    public void setIdentifier(String identifier) {
        this.identifier = identifier;
    }

    /** The hash of the secret of the cookie. */
    public String getHashedSecret() {
        return hashedSecret;
    }

    /** Sets the hash of the secret of the cookie. */
    public void setHashedSecret(String hashedSecret) {
        this.hashedSecret = hashedSecret;
    }

    /** When the saved login was last used, in milliseconds. */
    public Long getLastAccess() {
        return lastAccess;
    }

    /** Sets when the saved login was last used. */
    public void setLastAccess(Long lastAccess) {
        this.lastAccess = lastAccess;
    }

    /** The secret of the cookie, only on a new saved login (never stored). */
    public String getPlainSecret() {
        return plainSecret;
    }

    /** Sets the secret of the cookie of a new saved login. */
    public void setPlainSecret(String plainSecret) {
        this.plainSecret = plainSecret;
    }

    /** When the saved login was made, in milliseconds. */
    public Long getCreate() {
        return create;
    }

    /** Sets when the saved login was made. */
    public void setCreate(Long create) {
        this.create = create;
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) return false;

        PersistedLoginInfo that = (PersistedLoginInfo) o;
        return identifier.equals(that.identifier);
    }

    @Override
    public int hashCode() {
        return identifier.hashCode();
    }
}
