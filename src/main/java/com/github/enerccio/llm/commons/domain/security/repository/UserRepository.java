package com.github.enerccio.llm.commons.domain.security.repository;

import com.github.enerccio.llm.commons.domain.repository.BaseRepository;
import com.github.enerccio.llm.commons.domain.security.model.User;

public interface UserRepository extends BaseRepository<User> {

    Long findByName(String name) throws Exception;

    boolean existsUsers() throws Exception;

    long countAdmins() throws Exception;

}
