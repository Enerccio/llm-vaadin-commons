package com.github.enerccio.llm.commons.domain.model;

import jakarta.persistence.*;

import java.util.Date;
import java.util.Objects;

/**
 * The base of every entity: the database id, the stable uuid used in URLs, backups and exports, the soft delete flag and the times of
 * creation and of the last change.
 */
@MappedSuperclass
public class BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.AUTO)
    private Long id;

    @Column(unique = true, nullable = false, length = 36)
    private String uuid;

    @Column(nullable = false, name = "is_deleted")
    private boolean deleted = false;

    @SuppressWarnings("deprecation")
    @Temporal(TemporalType.TIMESTAMP)
    private Date creation;

    @SuppressWarnings("deprecation")
    @Temporal(TemporalType.TIMESTAMP)
    private Date modification;

    /** The database id, {@code null} before the entity is saved. */
    public Long getId() {
        return id;
    }

    /** Sets the database id. */
    public void setId(Long id) {
        this.id = id;
    }

    /** The stable identifier of the entity, used in URLs, backups and exports. */
    public String getUuid() {
        return uuid;
    }

    /** Sets the stable identifier of the entity. */
    public void setUuid(String uuid) {
        this.uuid = uuid;
    }

    /** Whether the entity is deleted (soft delete: it stays until the cleanup purges it). */
    public boolean isDeleted() {
        return deleted;
    }

    /** Sets whether the entity is deleted. */
    public void setDeleted(boolean deleted) {
        this.deleted = deleted;
    }

    /** When the entity was created. */
    public Date getCreation() {
        return creation;
    }

    /** Sets when the entity was created. */
    public void setCreation(Date creation) {
        this.creation = creation;
    }

    /** When the entity was last changed. */
    public Date getModification() {
        return modification;
    }

    /** Sets when the entity was last changed. */
    public void setModification(Date modification) {
        this.modification = modification;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof BaseEntity that)) return false;
        return Objects.equals(getId(), that.getId());
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(getId());
    }
}
