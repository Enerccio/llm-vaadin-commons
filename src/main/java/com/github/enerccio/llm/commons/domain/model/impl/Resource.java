package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import jakarta.persistence.*;

/**
 * A file of a user (an image, an attachment of an object, a file of an agent's workspace). An
 * {@link ExtendableEntity} since V33: extensions keep their own data about a file under their key of
 * {@link #getAttributes()}, which a {@code ResourceService.copy} and the application's backups and exports carry along.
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
     * Whether the file is in a storage location of the administrator ({@code StorageLocationService}) and not in the
     * folder of the owner. An extended attribute, no column: no query filters by it (an external file has no
     * {@link #hash}, so the search for the same content never finds it).
     */
    @Transient
    @ExtendedAttribute
    private Boolean external = false;

    /**
     * Set only on a resource that {@code ResourceService} gave to a reader of somebody else's published object: the owner, whose folder holds the
     * file. Never stored.
     */
    @Transient
    private User servedFrom;

    /**
     * The owner whose folder holds the file, set only on a resource given to a reader of somebody else's published object; never stored.
     */
    public User getServedFrom() {
        return servedFrom;
    }

    /** Sets the owner whose folder holds the file. */
    public void setServedFrom(User servedFrom) {
        this.servedFrom = servedFrom;
    }

    /** The MIME type of the file. */
    public String getMimeType() {
        return mimeType;
    }

    /** Sets the MIME type of the file. */
    public void setMimeType(String mimeType) {
        this.mimeType = mimeType;
    }

    /**
     * Whether the file is in a storage location ({@code StorageLocationService}); the {@link #getPath() path} then is
     * {@code <id of the location>/<path in it>}. Read the file through {@code ResourceService}, never by the path.
     */
    public boolean isExternal() {
        return Boolean.TRUE.equals(external);
    }

    /** Sets whether the file is in a storage location. */
    public void setExternal(boolean external) {
        this.external = external;
    }

    /**
     * The name of the file in the images or resources folder of the owner; for an {@link #isExternal() external} file
     * the id of the storage location and the path in it, never an absolute path.
     */
    public String getPath() {
        return path;
    }

    /** Sets the path of the file. */
    public void setPath(String path) {
        this.path = path;
    }

    /** The name of the file when it was uploaded. */
    public String getOriginalName() {
        return originalName;
    }

    /** Sets the name of the file when it was uploaded. */
    public void setOriginalName(String originalName) {
        this.originalName = originalName;
    }

    /** The hash of the content, which finds a file that is stored already; {@code null} for an {@link #isExternal() external} file. */
    public String getHash() {
        return hash;
    }

    /** Sets the hash of the content. */
    public void setHash(String hash) {
        this.hash = hash;
    }

    /** The size of the file in bytes. */
    public long getSize() {
        return size;
    }

    /** Sets the size of the file in bytes. */
    public void setSize(long size) {
        this.size = size;
    }

    /** The id of the object that uses the file (with {@link #getClazz()}), bookkeeping only. */
    public Long getObjectId() {
        return objectId;
    }

    /** Sets the id of the object that uses the file. */
    public void setObjectId(Long objectId) {
        this.objectId = objectId;
    }

    /** The class name of the object that uses the file. */
    public String getClazz() {
        return clazz;
    }

    /** Sets the class name of the object that uses the file. */
    public void setClazz(String clazz) {
        this.clazz = clazz;
    }
}
