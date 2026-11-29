package com.github.enerccio.llm.commons.domain.security.service;

import com.github.enerccio.llm.commons.domain.security.PersistedLoginInfo;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.repository.UserRepository;
import com.github.enerccio.llm.commons.domain.service.BaseService;

import java.util.List;

/** The users: logins with throttling and lockout, passwords, saved logins and the administration of the users. */
public interface UserService extends BaseService<User, UserRepository> {

    /** Whether there is any user that is not deleted. */
    boolean existsUsers() throws Exception;
    /** The user with the login, {@code null} when there is none. */
    User findByName(String name) throws Exception;
    /** Whether the login is free for the user (no other user has it). */
    boolean isLoginAvailable(User user, String login) throws Exception;
    /** Whether the user is the only administrator. */
    boolean isLastAdmin(User user) throws Exception;
    /** Deletes the user; an administrator's action, refused for the last administrator. */
    void deleteUser(User user) throws Exception;
    /** Same as {@link #authenticate(String, String, String)} without per-address throttling. */
    boolean authenticate(String username, String password) throws Exception;

    /**
     * @param clientAddress address the attempt came from, used for in-memory throttling; null or blank to skip it
     */
    boolean authenticate(String username, String password, String clientAddress) throws Exception;

    /**
     * Creates a user with the password (blank: none, the user then logs in with the login only). The first user of an
     * installation is created by whoever sets it up, every other one by an administrator.
     *
     * @throws SecurityException        users exist and the caller is not an administrator
     * @throws IllegalArgumentException the login is not allowed ({@code LoginRules})
     * @throws IllegalStateException    another user has the login
     */
    User create(User user, String password) throws Exception;

    /**
     * Sets a new password and ends the saved logins and the other sessions of the user. For the user themselves or an
     * administrator.
     *
     * @throws SecurityException for anybody else
     */
    User changePassword(User user, String password) throws Exception;

    /**
     * Keeps a saved (remember-me) login of a user who has just logged in with the password; the session has no current
     * user yet at that moment, so {@link #save} would refuse it.
     *
     * @throws IllegalStateException saved logins are switched off ({@code Configuration.allowPersistentLogin})
     */
    void rememberLogin(User user, PersistedLoginInfo persistedLoginInfo) throws Exception;
    /** Removes the password of the user, their saved logins and the lockout, and ends their sessions; an administrator's action. */
    User clearPassword(User user) throws Exception;
    /** Ends a login lockout and forgets the failed attempts; an administrator's action. */
    User unlock(User user) throws Exception;
    /** Forgets every saved (remember-me) login of the user, so each of their browsers has to log in again; an administrator's action. */
    User clearSavedLogins(User user) throws Exception;
    /**
     * Logs the user out everywhere: forgets every saved (remember-me) login and ends every session of the user that is open
     * now, except the caller's own (which goes on, without a saved login). For the user themselves or an administrator.
     *
     * @throws SecurityException for anybody else
     */
    User logoutEverywhere(User user) throws Exception;
    /** The saved login of the cookie when it is valid (updates when it was used), {@code null} otherwise. */
    PersistedLoginInfo authenticateFromCookie(User user, String cookieIdentifier, String cookieSecret) throws Exception;

    /** Forgets a saved login of the user. */
    void deletePersistedLoginInfo(User user, PersistedLoginInfo persistedLoginInfo) throws Exception;
    /** The saved logins of the user. */
    List<PersistedLoginInfo> getPersistedLoginInfo(User user) throws Exception;
    /** A new saved login of the user with a new secret, not added yet. */
    PersistedLoginInfo generateNewPersistentInfo(User user) throws Exception;
    /** Adds a saved login of the user (dropping the expired ones). */
    void addPersistedLoginInfo(User user, PersistedLoginInfo persistedLoginInfo) throws Exception;
}
