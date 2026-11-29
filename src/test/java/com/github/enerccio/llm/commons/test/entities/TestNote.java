package com.github.enerccio.llm.commons.test.entities;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A test entity (table {@code test_notes}) that a {@link TestCard} owns ({@code OWNS}). */
@Entity
@Table(name = "test_notes")
public class TestNote extends ExtendableEntity {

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
