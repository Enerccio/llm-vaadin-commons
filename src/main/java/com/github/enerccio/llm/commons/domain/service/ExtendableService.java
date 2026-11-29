package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.repository.ExtendableRepository;

public interface ExtendableService<T extends ExtendableEntity, R extends ExtendableRepository<T>> extends OwnedService<T, R> {

}
