package com.github.enerccio.llm.commons.domain.security.service;

import com.github.enerccio.llm.commons.domain.security.PersistedLoginInfo;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.repository.UserRepository;
import com.github.enerccio.llm.commons.domain.service.BaseService;

import java.util.List;

public interface UserService extends BaseService<User, UserRepository> {

    boolean existsUsers() throws Exception;
    User findByName(String name) throws Exception;
    boolean isLoginAvailable(User user, String login) throws Exception;
    boolean isLastAdmin(User user) throws Exception;
    void deleteUser(User user) throws Exception;
    /** Same as {@link #authenticate(String, String, String)} without per-address throttling. */
    boolean authenticate(String username, String password) throws Exception;

    /**
     * @param clientAddress address the attempt came from, used for in-memory throttling; null or blank to skip it
     */
    boolean authenticate(String username, String password, String clientAddress) throws Exception;
    User changePassword(User user, String password) throws Exception;
    User clearPassword(User user) throws Exception;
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
    PersistedLoginInfo authenticateFromCookie(User user, String cookieIdentifier, String cookieSecret) throws Exception;

    void deletePersistedLoginInfo(User user, PersistedLoginInfo persistedLoginInfo) throws Exception;
    List<PersistedLoginInfo> getPersistedLoginInfo(User user) throws Exception;
    PersistedLoginInfo generateNewPersistentInfo(User user) throws Exception;
    void addPersistedLoginInfo(User user, PersistedLoginInfo persistedLoginInfo) throws Exception;
}
