package com.github.enerccio.llm.commons.domain.model;

import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MappedSuperclass;

/**
 * Everything a user owns belongs to them, once deleted user is purged by cleanup, all their data is purged with them.
 */
@MappedSuperclass
@CleanupReference(field = "owner", value = Policy.OWNED_BY)
public class OwnedEntity extends BaseEntity {

    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "userId", nullable = true)
    private User owner;

    /** The user the entity belongs to. */
    public User getOwner() {
        return owner;
    }

    /** Sets the user the entity belongs to. */
    public void setOwner(User owner) {
        this.owner = owner;
    }
}
