package com.github.enerccio.llm.commons.domain.repository.impl;

import com.github.enerccio.llm.commons.domain.model.OwnedEntity;
import com.github.enerccio.llm.commons.domain.repository.OwnedRepository;
import com.github.enerccio.llm.commons.domain.security.model.User;
import jakarta.persistence.TypedQuery;

import java.util.List;

/** The JPA repository of entities that belong to a user. */
public abstract class JpaOwnedRepository<T extends OwnedEntity> extends JpaBaseRepository<T> implements OwnedRepository<T> {

    @Override
    public List<T> findAll(User user) throws Exception {
        TypedQuery<T> query = entityManager.createQuery("SELECT e FROM " + getEntityType() + " e WHERE e.deleted = false AND e.owner.id = :owner", getEntityClass())
                .setParameter("owner", user.getId());
        List<T> entities = query.getResultList();
        for (T t : entities)
            hydrate(t);
        return entities;
    }

    @Override
    public T findByUuid(String uuid, User user) throws Exception {
        List<T> results = entityManager.createQuery("SELECT e FROM " + getEntityType() + " e WHERE e.uuid = :uuid AND e.deleted = false AND e.owner.id = :owner", getEntityClass())
                .setParameter("uuid", uuid)
                .setParameter("owner", user.getId())
                .setMaxResults(1)
                .getResultList();
        return results.isEmpty() ? null : hydrate(results.getFirst());
    }

    @Override
    public List<Long> findAllIds(User user) throws Exception {
        TypedQuery<Long> query = entityManager.createQuery("SELECT e.id FROM " + getEntityType() + " e WHERE e.deleted = false AND e.owner.id = :owner", Long.class)
                .setParameter("owner", user.getId());
        return query.getResultList();
    }

    @Override
    public List<Long> findStoredOwnerId(Long id) throws Exception {
        return entityManager.createQuery("SELECT o.id FROM " + getEntityType() + " e LEFT JOIN e.owner o WHERE e.id = :id", Long.class)
                .setParameter("id", id)
                .getResultList();
    }

}
