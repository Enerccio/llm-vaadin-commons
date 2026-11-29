package com.github.enerccio.llm.commons.domain.repository;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;

public interface ExtendableRepository<T extends ExtendableEntity> extends OwnedRepository<T> {

}
