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

    /**
     * The owner that the row has in the database, whatever the entity object says: empty when there is no row of the id, one element
     * (the owner's id, {@code null} for a row without an owner) when there is one. Deleted rows count.
     */
    List<Long> findStoredOwnerId(Long id) throws Exception;
    /** The entity of the user with the uuid, {@code null} when the user has none. */
    T findByUuid(String uuid, User user) throws Exception;

}
