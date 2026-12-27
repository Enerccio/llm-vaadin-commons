package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.model.impl.Resource;
import com.github.enerccio.llm.commons.domain.security.model.User;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;

/**
 * Storage locations: folders outside the data folder of the application (a mounted disk) for big files, set up by an
 * administrator, who also says which users may use each. A {@link Resource} whose file is in one is
 * {@link Resource#isExternal() external}; its path is {@code <id of the location>/<path in it>}, so the folder can move.
 * <ul>
 * <li>{@link Mode#MANAGED}: the application writes the files ({@link #store}), into a folder per user (named by the uuid of
 * the user), and the clean-up of resource files ({@link ResourceGarbageService}) deletes those that no resource uses.</li>
 * <li>{@link Mode#LINKED}: the files are there already; {@link #listFiles} and {@link #attach} reference them, and they are
 * never written, moved or deleted.</li>
 * </ul>
 * Everything a user does with a location needs the right to it, also reading a file of a resource later: a user who loses
 * the right keeps the resources, their files are unavailable. A file is unavailable too (never an error, never taken for
 * deleted) when its location is gone or not mounted. A managed folder has a {@link #MARKER marker file} with the id of the
 * location: without it the disk is taken for not mounted, so nothing is written into an empty mount point.
 */
public interface StorageLocationService {

    /** The name of the marker file in the folder of a managed location, its content is the id of the location. */
    String MARKER = ".storage-location";

    /** How the files of a location are handled. */
    enum Mode {
        /** The application writes and deletes the files. */
        MANAGED,
        /** The files are only read. */
        LINKED
    }

    /** What is wrong with a storage location. */
    enum Problem {
        /** The name is empty. */
        NAME_MISSING,
        /** Another location has the name. */
        NAME_TAKEN,
        /** The folder is not an absolute path. */
        FOLDER_NOT_ABSOLUTE,
        /** The folder does not exist (or is not a folder). */
        FOLDER_MISSING,
        /** The folder can't be read. */
        NOT_READABLE,
        /** The folder of a managed location can't be written. */
        NOT_WRITABLE,
        /** The folder holds the application's own files, or is one of them. */
        PROTECTED_FOLDER,
        /** The folder overlaps the one of another location, and one of the two is managed. */
        OVERLAPS,
        /** The folder is marked as the one of another managed location (of this or another installation). */
        OTHER_LOCATION,
        /** The marker of the location is not in the folder: the disk is not mounted. */
        NOT_MOUNTED
    }

    /**
     * A location, for administrators.
     *
     * @param id     its id, {@code null} for a new one
     * @param name   the name the users see
     * @param folder the absolute path of the folder on the server
     * @param mode   managed or linked, fixed once the location is saved
     * @param users  uuids of the users who may use it, administrators too only when they are named
     */
    record StorageLocation(String id, String name, String folder, Mode mode, List<String> users) {
    }

    /**
     * A location as its users see it, without the folder.
     *
     * @param available whether the folder is there now
     */
    record UserLocation(String id, String name, Mode mode, boolean available) {
    }

    /**
     * A file or folder of a linked location.
     *
     * @param path   the path in the location, with {@code /}, for {@link #listFiles} (a folder) and {@link #attach} (a file)
     * @param folder whether it is a folder
     */
    record LocationFile(String name, String path, boolean folder, long size, long lastModified) {
    }

    // administrators

    /** All the locations by name, for administrators. */
    List<StorageLocation> findAll() throws Exception;

    /**
     * Saves a location, for administrators. The folder of a new managed location (or a changed one) is checked and gets the
     * marker; to change the name or the users of a location the folder need not be there.
     *
     * @throws StorageLocationException when it can't be saved
     * @throws IllegalArgumentException when the mode of a saved location is changed, or the location doesn't exist
     */
    StorageLocation save(StorageLocation location) throws Exception;

    /**
     * Removes the location, for administrators. No file is touched; the resources that use it stay, unavailable. A new
     * location with the same folder and mode is the same one again: their files are found.
     */
    void delete(String id) throws Exception;

    /**
     * Checks a location, saved or not, for administrators: the folder is there, readable, and writable when it is managed (a
     * file is written and deleted).
     *
     * @return the problem, {@code null} when it works
     */
    Problem test(StorageLocation location) throws Exception;

    /** How many resources, the deleted ones in the trash too, use files of the location (each file once), for administrators. */
    long countFilesInUse(String id) throws Exception;

    /** The folder of a managed location, {@code null} when it is not one or is not available; for administrators (the clean-up). */
    Path managedFolder(String id) throws Exception;

    // users

    /** The locations the current user may use, by name. */
    List<UserLocation> findForUser() throws Exception;

    /** Whether the current user may use the location and its folder is there. */
    boolean isAvailable(String locationId) throws Exception;

    /** Whether the file of the resource (external or not) of the current user, or one given to them as a reader, is there. */
    boolean isAvailable(Resource resource) throws Exception;

    /** Same as {@link #store(String, InputStream, String, String, Class, Long)}, not linked to an object. */
    default Resource store(String locationId, InputStream content, String originalName, String mimeType) throws Exception {
        return store(locationId, content, originalName, mimeType, null, null);
    }

    /**
     * Stores a file in a managed location as a new resource of the current user, straight from the stream: it is never in
     * memory. Call it outside a transaction, a long copy would hold the write lock of the database. Every call stores a file
     * of its own, equal content is not looked for. The stream is not closed.
     *
     * @param mimeType the type; blank is guessed from the name
     * @param clazz    with {@code objectId} the object that uses it ({@link ResourceService#link}), or {@code null}
     * @throws SecurityException        when the user may not use the location
     * @throws IllegalArgumentException when it is not a managed location
     * @throws IOException              when the location is not available, or the file can't be written (nothing stays)
     */
    Resource store(String locationId, InputStream content, String originalName, String mimeType, Class<?> clazz, Long objectId)
            throws Exception;

    /**
     * The files and folders of a folder of a linked location, folders first, by name. Hidden ones (they can't be attached either) and links that lead out of
     * the location are left out.
     *
     * @param folder a path in the location, {@code null} or empty for the location itself
     * @throws SecurityException        when the user may not use the location
     * @throws IllegalArgumentException when it is not a linked location, or the path leads out of it
     * @throws IOException              when the location or the folder is not available
     */
    List<LocationFile> listFiles(String locationId, String folder) throws Exception;

    /** Same as {@link #attach(String, String, Class, Long)}, not linked to an object. */
    default Resource attach(String locationId, String path) throws Exception {
        return attach(locationId, path, null, null);
    }

    /**
     * Makes a new resource of the current user that references a file of a linked location. The file is not copied.
     *
     * @param path the path of the file in the location
     * @throws SecurityException        when the user may not use the location
     * @throws IllegalArgumentException when it is not a linked location, or the path leads out of it
     * @throws IOException              when the location or the file is not available
     */
    Resource attach(String locationId, String path, Class<?> clazz, Long objectId) throws Exception;

    /**
     * Makes a resource of the current user from the reference of an external one in an export (a backup). Nothing has to be
     * there: the file is found when the current user could use it ({@link #resolve}), else the resource is unavailable.
     *
     * @param path the {@link Resource#getPath() path} the exported resource had
     * @throws IllegalArgumentException when it is not the path of an external resource
     */
    Resource addReference(String path, String originalName, String mimeType, long size) throws Exception;

    // for ResourceService

    /**
     * The file of an external resource of the owner, {@code null} when it is not available: the owner may not use the location
     * (any more), the location is gone or not mounted, the file is missing, or its path leads out of the location. A file of a
     * managed location must be in the owner's own folder.
     */
    File resolve(Resource resource, User owner) throws Exception;
}
