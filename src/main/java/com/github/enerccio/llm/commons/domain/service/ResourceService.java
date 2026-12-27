package com.github.enerccio.llm.commons.domain.service;

import com.google.gson.JsonObject;
import com.github.enerccio.llm.commons.domain.model.impl.Resource;
import com.github.enerccio.llm.commons.domain.repository.ResourceRepository;
import com.github.enerccio.llm.commons.domain.security.model.User;

import java.io.File;
import java.util.Collection;
import java.util.Date;
import java.util.List;

/**
 * The stored files of the users (images, attachments, files of the workspace): upload, read, deduplicate by hash, list and count.
 * The file of an {@link Resource#isExternal() external} resource is in a storage location ({@link StorageLocationService}, which
 * makes such resources); it is read here like any other, and is missing while it is not available.
 */
public interface ResourceService extends ExtendableService<Resource, ResourceRepository> {

    /** Stores the content as a new resource of the current user; the file of one with the same content is reused. */
    Resource upload(String filename, byte[] content, String contentType) throws Exception;

    /**
     * The file an upload handler writes into before the upload is given to {@link #saveFile}: a new {@code <uuid>.part} in the
     * resources folder of the current user (not created). Nothing else is done with it: a caller that does not store it deletes it.
     */
    File newUploadFile() throws Exception;

    /**
     * Stores a file that is already in the folder of the current user (such as the {@link #newUploadFile() upload file}), without
     * reading it into memory: what {@link #upload} does for a byte array. The SHA-256 and the size are computed from the file; when
     * another resource of the user has the same content (same hash, size and bytes, in the same folder), the file is deleted and the
     * new resource uses the file of the other one, else the file is moved to {@code <uuid>.<extension of originalName>} in the images
     * folder for an {@code image/*} type and the resources folder for the others. Images are taken as they are (not checked or
     * converted, unlike {@link #uploadImage}).
     *
     * @param file         a file directly in the resources or images folder of the current user
     * @param mimeType     the type; blank is {@code application/octet-stream}
     * @return the saved resource, not linked to anything
     * @throws IllegalArgumentException if the file is not a file of the user's resources or images folder
     */
    Resource saveFile(File file, String originalName, String mimeType) throws Exception;

    /**
     * Same as {@link #saveFile(File, String, String)}, the resource is linked to the object that uses it.
     *
     * @see #link
     */
    Resource saveFile(File file, String originalName, String mimeType, Class<?> clazz, Long objectId) throws Exception;

    /**
     * Soft deletes the resources of the current user with the original name that no object took (not {@link #link linked}) and
     * that were made before the date: uploads a caller stored ahead and that were never used. The files stay (cleanup purges them).
     *
     * @return number of the deleted resources
     */
    int deleteUnlinked(String originalName, Date before) throws Exception;

    /** The resource of the user whose content has the hash, {@code null} when there is none. */
    Resource findByHash(String hash, User owner) throws Exception;

    /**
     * The largest external file {@link #getResourceData} and {@link #readForReader} read into memory.
     */
    int MAX_EXTERNAL_BYTES_IN_MEMORY = 256 * 1024 * 1024;

    /**
     * The content of the file of the resource. A big file is streamed instead ({@link #getResourceFile},
     * {@code ui.widgets.ResourceStreamHandler}).
     *
     * @throws java.io.IOException when the file is missing or not available, or an external one is larger than
     *                             {@link #MAX_EXTERNAL_BYTES_IN_MEMORY}
     */
    byte[] getResourceData(Resource resource) throws Exception;

    /**
     * @return the file with the content of the resource of the current user, for streaming it. It may not exist: always
     * ask {@code isFile()}, the file of an external resource is not there while it is not available
     */
    File getResourceFile(Resource resource) throws Exception;

    /**
     * Makes another resource of the current user for the same file, for an object that must not share the resource
     * with the original (a cloned object). Files are never changed, so the copy does not copy the file (an external one neither,
     * available or not). The data of the
     * extensions ({@link Resource#getAttributes()}) is copied.
     *
     * @return the copy, not linked to anything
     * @throws IllegalArgumentException if the resource is not the user's
     */
    Resource copy(Resource resource) throws Exception;

    /**
     * Gives the user's resource the data of the extensions from an export (a backup, an exported file) and saves it; the
     * resource as it is for null or empty attributes.
     *
     * @throws IllegalArgumentException if the resource is not the user's
     */
    Resource withAttributes(Resource resource, JsonObject attributes) throws Exception;

    /**
     * A new image of the current user with the content of an image of another user: the images of an object that user shared, when
     * the current user takes a copy of it. The caller has checked that the user may see the image (it is shown by an entry of a
     * object shared with them by its owner).
     *
     * @return the copy, null when the owner has no such image (or it is deleted)
     */
    Resource copyImageOf(String uuid, User owner) throws Exception;

    /**
     * Largest image {@link #uploadImage} accepts.
     */
    int MAX_IMAGE_BYTES = 10 * 1024 * 1024;

    /**
     * Stores an image for the current user. The format (PNG, JPEG, GIF or WebP) is detected from the content, the
     * type sent by the client is not trusted.
     *
     * @throws IllegalArgumentException if the content is not a supported image or is larger than {@link #MAX_IMAGE_BYTES}
     */
    Resource uploadImage(String filename, byte[] content) throws Exception;

    /**
     * Same as {@link #uploadImage(String, byte[])}, the resource is linked to the object that uses the image.
     *
     * @see #link
     */
    Resource uploadImage(String filename, byte[] content, Class<?> clazz, Long objectId) throws Exception;

    /**
     * Notes which object uses the resource. Bookkeeping only: it is not checked, nothing is cleaned up with it.
     */
    Resource link(Resource resource, Class<?> clazz, Long objectId) throws Exception;

    /**
     * Forgets the object linked by {@link #link}.
     */
    Resource unlink(Resource resource) throws Exception;

    /**
     * @param description the linked object as text (class and id)
     * @param present     false if the object is deleted or doesn't exist
     */
    record ResourceLink(String description, boolean present) {
    }

    /**
     * @return the object the resource is linked to, null if it is not linked
     */
    ResourceLink describeLink(Resource resource) throws Exception;

    /**
     * Resources of the current user for a lazy table.
     *
     * @param sortProperty one of creation, originalName, mimeType, size
     */
    List<Resource> findPageForUser(int offset, int limit, String sortProperty, boolean ascending) throws Exception;

    /** How many resources the current user has. */
    long countForUser() throws Exception;

    /**
     * The resources of the current user grouped by the object that uses them, for the table of resources.
     *
     * @param sortProperty one of creation, size, originalName (by the object)
     */
    List<ResourceRepository.ResourceGroup> findGroupPageForUser(int offset, int limit, String sortProperty, boolean ascending) throws Exception;

    /** How many groups the resources of the current user make, see {@code findGroupPageForUser}. */
    long countGroupsForUser() throws Exception;

    /**
     * Same as {@link #findPageForUser} for the resources of one group (null class and id: linked to nothing).
     */
    List<Resource> findPageOfGroupForUser(ResourceRepository.ResourceGroup group, int offset, int limit, String sortProperty, boolean ascending) throws Exception;

    /** How many resources the group of the current user has. */
    long countOfGroupForUser(ResourceRepository.ResourceGroup group) throws Exception;

    /**
     * @return the object the group of resources belongs to, null for the group of the resources linked to nothing
     */
    ResourceLink describeGroup(ResourceRepository.ResourceGroup group) throws Exception;

    /**
     * Replaces the content of the resource of the current user: the new content is written as a new file and the
     * resource points to it, so everything that references the resource keeps working. The old file stays in the
     * folder. The new file of an external resource is stored in the folder of the user, the resource is not external any more and the
     * external file is left alone. An image can be replaced only by an image (see {@link #uploadImage}).
     *
     * @throws IllegalArgumentException if the resource is not the user's, or the content is not acceptable
     */
    Resource replace(Resource resource, String filename, byte[] content, String contentType) throws Exception;

    /**
     * Soft deletes the resources of the current user with given uuids (cleanup purges them later), the files stay.
     * Other uuids are ignored.
     *
     * @return number of the deleted resources
     */
    int softDelete(Collection<String> uuids) throws Exception;

    /**
     * @return image of the current user, null if there is none with such uuid (or it is not an image, or not theirs)
     */
    Resource findImage(String uuid) throws Exception;

    /**
     * An image of the current user, or an image linked to an object they may view ({@link SharedResources}): a published one, when its
     * setting of the application lets readers see the images.
     * The content of the returned resource can be read with {@link #getResourceData} either way.
     *
     * @return the image, null when it is none of these
     */
    Resource findImageForReader(String uuid, String manuscriptUuid) throws Exception;

    /**
     * A resource of the current user of any type, or one linked to an object they may view ({@link SharedResources}): what
     * {@link #findImageForReader} is for images and {@link #readForReader} for the others, without reading the file. The file of the
     * returned resource is given by {@link #getResourceFile} either way.
     *
     * @param sharedUuid the uuid of the published object, {@code null} for the user's own resources only
     * @return the resource, null when it is none of these
     */
    Resource findForReader(String resourceUuid, String sharedUuid) throws Exception;

    /**
     * The content of a resource that is linked to an object the current user may view: their own, or a published
     * one, whoever owns it (the resource is read from its owner's folder). This is how the readers of a published object get the
     * files its parts carry (the audio of the Audiobook extension). Images are not read this way, see {@link #findImageForReader}.
     *
     * @return the bytes, null when the object can't be viewed by the user, or the resource is deleted, belongs to somebody else
     * than the owner of the object, is an image, or is not linked to the object
     */
    byte[] readForReader(String resourceUuid, String manuscriptUuid) throws Exception;

}
