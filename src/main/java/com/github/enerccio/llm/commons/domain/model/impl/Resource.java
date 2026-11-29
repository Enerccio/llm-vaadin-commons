package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.security.model.User;
import jakarta.persistence.*;

/**
 * A file of a user (an image of a lore entry, a picture of a part, a file of an agent's workspace). An
 * {@link ExtendableEntity} since V33: extensions keep their own data about a file under their key of
 * {@link #getAttributes()}, which a {@code ResourceService.copy}, a book backup and a lorebook file carry along.
 */
@Entity
@Table(name = "resources")
public class Resource extends ExtendableEntity {

    private String mimeType;

    private String path;

    @Lob
    private String originalName;

    @Lob
    private String hash;

    private long size;

    /**
     * Id of the object that uses the resource, together with {@link #clazz}. Bookkeeping only: nothing is cleaned up
     * with it, and the object may be gone or never have existed.
     */
    private Long objectId;

    /**
     * Class name of the object that uses the resource, see {@link #objectId}.
     */
    @Column(length = 255)
    private String clazz;

    /**
     * Set only on a resource that {@code ResourceService} gave to a reader of somebody else's published book: the owner, whose folder holds the
     * file. Never stored.
     */
    @Transient
    private User servedFrom;

    public User getServedFrom() {
        return servedFrom;
    }

    public void setServedFrom(User servedFrom) {
        this.servedFrom = servedFrom;
    }

    public String getMimeType() {
        return mimeType;
    }

    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getOriginalName() {
        return originalName;
    }

    public void setOriginalName(String originalName) {
        this.originalName = originalName;
    }

    public String getHash() {
        return hash;
    }

    public void setHash(String hash) {
        this.hash = hash;
    }

    public long getSize() {
        return size;
    }

    public void setSize(long size) {
        this.size = size;
    }

    public Long getObjectId() {
        return objectId;
    }

    public void setObjectId(Long objectId) {
        this.objectId = objectId;
    }

    public String getClazz() {
        return clazz;
    }

    public void setClazz(String clazz) {
        this.clazz = clazz;
    }
}
