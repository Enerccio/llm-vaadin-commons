package com.github.enerccio.llm.commons.domain.repository;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;

import java.util.List;

/** The persistence of an entity class: finding, saving and deleting its rows. The services work through it, in their transactions. */
public interface BaseRepository<T extends BaseEntity> {

    /** The entity with the id, {@code null} when there is none. */
    T find(Long id) throws Exception;
    /** The id of the entity with the uuid, {@code null} when there is none. */
    Long find(String uuid) throws Exception;
    /** All entities of the class that are not deleted. */
    List<T> findAll() throws Exception;
    /** The ids of all entities of the class that are not deleted. */
    List<Long> findAllIds() throws Exception;
    /**
     * Saves the entity (a new one gets its uuid and creation) and sets its {@code modification} to now; a repository may also tell the
     * change to the entities that contain it.
     */
    T save(T t) throws Exception;
    /** Saves the entity and sets its {@code modification} to now, without the events a repository's {@link #save} may add. */
    T saveWithoutEvent(T t) throws Exception;

    /**
     * Saves the entity as it is: {@code modification} is not set to now, and nothing that follows a change of the entity
     * (see {@code JpaBaseRepository#changed}, a parent changes when its child does) happens. For a save that is not a change of
     * the content, like moving to another branch. A new entity still gets its first {@code modification}.
     */
    T saveWithoutModification(T t) throws Exception;
    /**
     * Deletes the entity: {@code hard} removes the row, otherwise it is marked deleted (soft delete) and saved; returns the saved entity of
     * a soft delete, {@code null} after a hard one.
     */
    T delete(T entity, boolean hard) throws Exception;
    /** Detaches the entity from the persistence context, so it is read fresh next time. */
    void evict(T entity) throws Exception;

}
