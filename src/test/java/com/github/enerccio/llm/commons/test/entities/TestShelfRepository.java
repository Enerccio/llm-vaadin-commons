package com.github.enerccio.llm.commons.test.entities;

import com.github.enerccio.llm.commons.domain.repository.impl.JpaExtendableRepository;

/** The repository of the {@link TestShelf}s. */
public class TestShelfRepository extends JpaExtendableRepository<TestShelf> {

    @Override
    protected Class<TestShelf> getEntityClass() {
        return TestShelf.class;
    }
}
