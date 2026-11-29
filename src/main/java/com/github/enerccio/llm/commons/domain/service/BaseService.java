package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.repository.BaseRepository;

import java.util.List;

/**
 * The service of an entity class, the transactional layer over its {@link
 * com.github.enerccio.llm.commons.domain.repository.BaseRepository}: what the UI and the other services call.
 */
public interface BaseService<T extends BaseEntity, R extends BaseRepository<T>> {

    /** The entity with the id, {@code null} when there is none. */
    T find(Long id) throws Exception;
    /** The entity read again from the database (by its id), {@code null} when it is gone. */
    T find(T t) throws Exception;
    /** The id of the entity with the uuid, {@code null} when there is none. */
    Long find(String uuid) throws Exception;
    /** All entities of the class that are not deleted. */
    List<T> findAll() throws Exception;
    /** The ids of all entities of the class that are not deleted. */
    List<Long> findAllIds() throws Exception;
    /** Saves the entity, see {@link com.github.enerccio.llm.commons.domain.repository.BaseRepository#save}. */
    T save(T t) throws Exception;
    /** Saves the entity without the events {@link #save} may add. */
    T saveWithoutEvent(T t) throws Exception;

    /**
     * Like {@link #save} but {@code modification} stays as it is (it is not a change of the content), see
     * {@link BaseRepository#saveWithoutModification}.
     */
    T saveWithoutModification(T t) throws Exception;
    /** Deletes the entity: {@code hard} removes the row, otherwise it is marked deleted and goes to the trash. */
    T delete(T entity, boolean hard) throws Exception;
    /** Detaches the entity from the persistence context, so it is read fresh next time. */
    void evict(T entity) throws Exception;

}
