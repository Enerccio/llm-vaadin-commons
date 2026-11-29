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

}
