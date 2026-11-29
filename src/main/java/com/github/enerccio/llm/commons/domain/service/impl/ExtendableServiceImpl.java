package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.repository.ExtendableRepository;
import com.github.enerccio.llm.commons.domain.service.ExtendableService;

/** The implementation of {@link com.github.enerccio.llm.commons.domain.service.ExtendableService}. */
public class ExtendableServiceImpl<T extends ExtendableEntity, R extends ExtendableRepository<T>> extends OwnedServiceImpl<T, R> implements ExtendableService<T, R> {

}
