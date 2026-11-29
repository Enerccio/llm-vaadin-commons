package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.model.OwnedEntity;
import com.github.enerccio.llm.commons.domain.repository.OwnedRepository;
import com.github.enerccio.llm.commons.domain.security.model.User;

import java.util.List;

/**
 * The service of entities that belong to a user. Code that acts for the current user reads through the {@code ...ForUser} methods, never by
 * raw ids.
 */
public interface OwnedService<T extends OwnedEntity, R extends OwnedRepository<T>> extends BaseService<T, R> {

    /** The entities of the user that are not deleted. */
    List<T> findAll(User user) throws Exception;
    /** The ids of the entities of the user that are not deleted. */
    List<Long> findAllIds(User user) throws Exception;
    /** The entities of the current user that are not deleted. */
    List<T> findAllForUser() throws Exception;
    /** The ids of the entities of the current user that are not deleted. */
    List<Long> findAllIdsForUser() throws Exception;

    /**
     * Finds entity by uuid owned by current user. Entities of other users and deleted entities are treated as
     * not found and null is returned.
     */
    T findForUser(String uuid) throws Exception;

}
