package com.github.enerccio.llm.commons.domain.model;

import jakarta.persistence.*;
import org.hibernate.annotations.DiscriminatorFormula;
import org.hibernate.annotations.DiscriminatorOptions;

/**
 * A row of the settings table: one class per kind of setting (the discriminator is the simple class name), each with its fields as extended
 * attributes.
 */
@Entity
@Table(name = "settings")
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorFormula("DTYPE")
@DiscriminatorOptions(insert = true)
public class Setting extends ExtendableEntity {

    /** A setting of this class. */
    public Setting() {
        this.dtype = this.getClass().getSimpleName();
    }

    @Column(name = "DTYPE", length = 255, updatable = false)
    protected String dtype;

    @Column(length = 64)
    private String key;

    /** The key of the setting, which tells rows of one class apart (a user, a source), {@code null} for a single row. */
    public String getKey() {
        return key;
    }

    /** Sets the key of the setting. */
    public void setKey(String key) {
        this.key = key;
    }
}
