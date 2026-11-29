package com.github.enerccio.llm.commons.test.entities;

import com.github.enerccio.llm.commons.domain.repository.impl.JpaExtendableRepository;

/** The repository of the {@link TestNote}s. */
public class TestNoteRepository extends JpaExtendableRepository<TestNote> {

    @Override
    protected Class<TestNote> getEntityClass() {
        return TestNote.class;
    }
}
