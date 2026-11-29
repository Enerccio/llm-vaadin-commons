package com.github.enerccio.llm.commons.domain.repository.impl;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.repository.BaseRepository;
import com.github.enerccio.llm.commons.domain.service.run.Runs;
import com.github.enerccio.llm.commons.utils.AppClock;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

import java.util.*;
import com.github.enerccio.llm.commons.domain.model.RestorePoints;

/**
 * The JPA implementation of {@link com.github.enerccio.llm.commons.domain.repository.BaseRepository}: saves with the uuid, the creation and
 * the modification, checks for stale saves ({@link StaleSaves}) and tells the runs what is saved and deleted.
 */
@SuppressWarnings("SqlSourceToSinkFlow")
public abstract class JpaBaseRepository<T extends BaseEntity> implements BaseRepository<T> {

    protected EntityManager entityManager;

    /**
     * Size of the lists of ids put into one {@code IN} clause, SQLite limits the number of bound parameters.
     */
    protected static final int CHUNK_SIZE = 500;

    /** The entity class of the repository. */
    protected abstract Class<T> getEntityClass();

    /** Splits the items into lists of at most {@link #CHUNK_SIZE}, for {@code IN} clauses. */
    protected static <E> List<List<E>> chunks(Collection<E> items) {
        List<E> all = items instanceof List<E> list ? list : new ArrayList<>(items);
        List<List<E>> chunks = new ArrayList<>();
        for (int i = 0; i < all.size(); i += CHUNK_SIZE) {
            chunks.add(all.subList(i, Math.min(all.size(), i + CHUNK_SIZE)));
        }
        return chunks;
    }

    /** The JPQL name of the entity class. */
    protected String getEntityType() {
        return getEntityClass().getSimpleName();
    }

    /** Completes an entity that was loaded (default: nothing), for repositories whose entities need more than JPA loads. */
    protected T hydrate(T t) throws Exception {
        return t;
    }

    @Override
    public T find(Long id) throws Exception {
        if (id == null) return null;
        return hydrate(entityManager.find(getEntityClass(), id));
    }

    @Override
    public Long find(String uuid) throws Exception {
        List<Long> results = entityManager.createQuery(
                "SELECT e.id FROM " + getEntityType() + " e WHERE e.uuid = :uuid",
                Long.class
        ).setParameter("uuid", uuid).setMaxResults(1).getResultList();
        if (results.isEmpty()) {
            return null;
        }
        return results.getFirst();
    }

    @Override
    public List<T> findAll() throws Exception {
        TypedQuery<T> query = entityManager.createQuery("SELECT e FROM " + getEntityType() + " e WHERE e.deleted = false", getEntityClass());
        List<T> entities = query.getResultList();
        for (T t : entities)
            hydrate(t);
        return entities;
    }

    @Override
    public List<Long> findAllIds() throws Exception {
        TypedQuery<Long> query = entityManager.createQuery("SELECT e.id FROM " + getEntityType() + " e WHERE e.deleted = false", Long.class);
        return query.getResultList();
    }

    @Override
    public T saveWithoutEvent(T entity) throws Exception {
        return write(entity, true);
    }

    @Override
    public T saveWithoutModification(T entity) throws Exception {
        return write(entity, false);
    }

    private T write(T entity, boolean touch) throws Exception {
        if (entity.getUuid() == null) {
            entity.setUuid(UUID.randomUUID().toString());
        }
        if (entity.getCreation() == null) {
            entity.setCreation(AppClock.now());
        }
        checkStale(entity);
        // what a generation writes is saved by the generation only
        Runs.saving(entity);
        if (entity.isDeleted()) {
            // a soft delete is a save; a run may hold the object
            Runs.deleting(entity);
        }
        if (touch || entity.getModification() == null) {
            entity.setModification(AppClock.now());
        }

        if (entity.getId() == null) {
            entityManager.persist(entity);
        } else {
            entity = entityManager.merge(entity);
        }
        entityManager.flush();
        StaleSaves.written(entityManager.getEntityManagerFactory(), entity);
        if (touch) {
            changed(entity);
        }
        return entity;
    }

    /**
     * A detached copy read before the last save of its row is a stale save, see {@link StaleSaves}. A managed entity is the row of
     * this transaction.
     */
    private void checkStale(T entity) {
        if (entity.getId() != null && !entityManager.contains(entity)) {
            StaleSaves.check(entityManager.getEntityManagerFactory(), entity);
        }
    }

    /**
     * Called after the entity was saved (not by {@link #saveWithoutModification}) or removed, for the repository whose
     * entity is a part of another one that has to show the change in its {@code modification}.
     */
    protected void changed(T entity) throws Exception {
    }

    @Override
    public T save(T entity) throws Exception {
        return saveWithoutEvent(entity);
    }

    @Override
    public T delete(T entity, boolean hard) throws Exception {
        if (!hard) {
            RestorePoints.mark(entity, entity.isDeleted());
            entity.setDeleted(true);
            return save(entity);
        }
        Runs.deleting(entity);
        changed(entity);
        entityManager.remove(entityManager.contains(entity) ? entity : entityManager.merge(entity));
        StaleSaves.removed(entityManager.getEntityManagerFactory(), entity);
        return null;
    }

    @Override
    public void evict(T entity) throws Exception {
        getEntityManager().detach(entity);
    }

    /** The entity manager of the persistence unit. */
    public EntityManager getEntityManager() {
        return entityManager;
    }

    /** Sets the entity manager of the persistence unit. */
    public void setEntityManager(EntityManager entityManager) {
        this.entityManager = entityManager;
    }
}
