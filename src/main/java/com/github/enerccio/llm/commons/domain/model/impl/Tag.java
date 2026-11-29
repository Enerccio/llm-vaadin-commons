package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** A tag of a user, put on objects through {@link TagRelation}s. */
@Entity
@Table(name = "tags")
public class Tag extends ExtendableEntity {

    @Column
    private String value;

    /** The text of the tag. */
    public String getValue() {
        return value;
    }

    /** Sets the text of the tag. */
    public void setValue(String value) {
        this.value = value;
    }

}
