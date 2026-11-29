package com.github.enerccio.llm.commons.test.entities;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * A test entity of the platform's own tests (table {@code test_shelves}): the owner of {@link TestCard}s, for the tests of
 * the cleanup and the trash without an application's entities.
 */
@Entity
@Table(name = "test_shelves")
public class TestShelf extends ExtendableEntity {

    @Column
    private String name;

    /** The label in the trash. */
    public String getName() {
        return name;
    }

    /** Sets the label. */
    public void setName(String name) {
        this.name = name;
    }
}
