package com.github.enerccio.llm.commons.domain.repository.impl;

import com.github.enerccio.llm.commons.domain.listener.ExtendableEntityListener;
import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.repository.ExtendableRepository;

import java.util.Objects;

/** The JPA repository of entities with extended attributes: they are written into their column before a save. */
public abstract class JpaExtendableRepository<T extends ExtendableEntity> extends JpaOwnedRepository<T> implements ExtendableRepository<T> {

    protected final ExtendableEntityListener listener = new ExtendableEntityListener();

    @Override
    public T save(T entity) throws Exception {
        listener.serialize(entity);
        T saved = super.save(entity);
        listener.keepCleared(entity, saved);
        listener.deserialize(saved);
        return saved;
    }

    @Override
    public T saveWithoutModification(T entity) throws Exception {
        listener.serialize(entity);
        T saved = super.saveWithoutModification(entity);
        listener.keepCleared(entity, saved);
        listener.deserialize(saved);
        return saved;
    }

    @Override
    public T saveWithoutEvent(T entity) throws Exception {
        entity = super.saveWithoutEvent(entity);
        listener.deserialize(entity);
        // extendedContent was set directly, so the fields were empty when it was written: _fulltext follows the
        // fields that were just read from it
        String fulltext = entity.get_fulltext();
        listener.updateFulltext(entity);
        if (!Objects.equals(fulltext, entity.get_fulltext())) {
            getEntityManager().flush();
        }
        return entity;
    }
}
