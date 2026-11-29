package com.github.enerccio.llm.commons.domain.repository;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;

/** The repository of entities with extended attributes. */
public interface ExtendableRepository<T extends ExtendableEntity> extends OwnedRepository<T> {

}
