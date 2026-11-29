package com.github.enerccio.llm.commons.domain.security.model;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;

/**
 * A user of the application: the login, the name, the password hash, the saved logins, whether an administrator, and the lockout after
 * failed logins.
 */
@Entity
@Table(name = "users")
public class User extends BaseEntity {

    @Column(unique = true, length = 64)
    private String login;

    @Lob
    private String fullName;

    @Lob
    private String passwordHash;

    @Lob
    private String savedLogins;

    private boolean isAdmin;

    private int failedLogins;

    private long lockedUntil;

    /** The login name, unique. */
    public String getLogin() {
        return login;
    }

    /** Sets the login name. */
    public void setLogin(String login) {
        this.login = login;
    }

    /** The full name of the user. */
    public String getFullName() {
        return fullName;
    }

    /** Sets the full name of the user. */
    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    /** The stored value of the password (salt, rounds and hash), {@code null} when the user has none. */
    public String getPasswordHash() {
        return passwordHash;
    }

    /** Sets the stored value of the password. */
    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    /** The saved logins of the user, serialized ({@link com.github.enerccio.llm.commons.domain.security.PersistedLoginInfo}). */
    public String getSavedLogins() {
        return savedLogins;
    }

    /** Sets the saved logins of the user, serialized. */
    public void setSavedLogins(String savedLogins) {
        this.savedLogins = savedLogins;
    }

    /** Whether the user is an administrator. */
    public boolean isAdmin() {
        return isAdmin;
    }

    /** Sets whether the user is an administrator. */
    public void setAdmin(boolean admin) {
        isAdmin = admin;
    }

    /** How many logins failed one after another. */
    public int getFailedLogins() {
        return failedLogins;
    }

    /** Sets how many logins failed one after another. */
    public void setFailedLogins(int failedLogins) {
        this.failedLogins = failedLogins;
    }

    /** Until when the login is locked after failed logins, in milliseconds; 0 when it is not. */
    public long getLockedUntil() {
        return lockedUntil;
    }

    /** Sets until when the login is locked. */
    public void setLockedUntil(long lockedUntil) {
        this.lockedUntil = lockedUntil;
    }
}
