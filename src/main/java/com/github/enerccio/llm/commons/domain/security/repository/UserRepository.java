package com.github.enerccio.llm.commons.domain.security.repository;

import com.github.enerccio.llm.commons.domain.repository.BaseRepository;
import com.github.enerccio.llm.commons.domain.security.model.User;

/** The repository of the users. */
public interface UserRepository extends BaseRepository<User> {

    /** The id of the user with the login, {@code null} when there is none. */
    Long findByName(String name) throws Exception;

    /** Whether there is any user that is not deleted. */
    boolean existsUsers() throws Exception;

    /** How many administrators there are that are not deleted. */
    long countAdmins() throws Exception;

    /**
     * @return the login the database holds for the user, whatever the entity in memory says; null for no such user
     */
    String findStoredLogin(Long id) throws Exception;

    /**
     * @return the logins of the users that are not deleted, by id
     */
    java.util.Map<Long, String> findLogins() throws Exception;

}
