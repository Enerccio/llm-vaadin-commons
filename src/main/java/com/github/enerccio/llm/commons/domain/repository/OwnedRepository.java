package com.github.enerccio.llm.commons.domain.repository;

import com.github.enerccio.llm.commons.domain.model.OwnedEntity;
import com.github.enerccio.llm.commons.domain.security.model.User;

import java.util.List;

/** The repository of entities that belong to a user. */
public interface OwnedRepository<T extends OwnedEntity> extends BaseRepository<T> {

    /** The entities of the user that are not deleted. */
    List<T> findAll(User user) throws Exception;
    /** The ids of the entities of the user that are not deleted. */
    List<Long> findAllIds(User user) throws Exception;
    /** The entity of the user with the uuid, {@code null} when the user has none. */
    T findByUuid(String uuid, User user) throws Exception;

}
