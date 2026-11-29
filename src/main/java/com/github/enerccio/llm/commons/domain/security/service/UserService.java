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
    /** Sets a new password of the user. */
    User changePassword(User user, String password) throws Exception;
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
