package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/** A tag on an object (its id and class name), plain or negative. */
@Entity
@Table(name = "t2e")
public class TagRelation extends ExtendableEntity {

    @ManyToOne
    @CleanupReference(Policy.OWNED_BY)
    private Tag tag;

    @CleanupReference(value = Policy.OWNED_BY, targetClassField = "clazz")
    private Long objectId;

    @Column(length = 255)
    private String clazz;

    @Column
    private boolean negative = false;

    /** The class name of the tagged object. */
    public String getClazz() {
        return clazz;
    }

    /** Sets the class name of the tagged object. */
    public void setClazz(String clazz) {
        this.clazz = clazz;
    }

    /** The tag. */
    public Tag getTag() {
        return tag;
    }

    /** Sets the tag. */
    public void setTag(Tag tag) {
        this.tag = tag;
    }

    /** The id of the tagged object. */
    public Long getObjectId() {
        return objectId;
    }

    /** Sets the id of the tagged object. */
    public void setObjectId(Long objectId) {
        this.objectId = objectId;
    }

    /** Whether the tag is one of the negative tags of the object (kept apart from its plain tags). */
    public boolean isNegative() {
        return negative;
    }

    /** Sets whether the tag is a negative tag of the object. */
    public void setNegative(boolean negative) {
        this.negative = negative;
    }
}
