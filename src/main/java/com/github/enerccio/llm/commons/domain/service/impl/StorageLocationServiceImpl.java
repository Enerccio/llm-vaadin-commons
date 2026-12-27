package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.model.impl.Resource;
import com.github.enerccio.llm.commons.domain.model.impl.settings.AppSettings;
import com.github.enerccio.llm.commons.domain.repository.ResourceRepository;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.service.ResourceService;
import com.github.enerccio.llm.commons.domain.service.SettingService;
import com.github.enerccio.llm.commons.domain.service.StorageLocationException;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The implementation of {@link StorageLocationService}: the locations are in {@link AppSettings#getStorageLocations()}. Every
 * path goes through {@link #inside}, which compares real paths, so neither {@code ..} nor a link leads out of a location.
 */
public class StorageLocationServiceImpl implements StorageLocationService {

    private static final Logger log = LoggerFactory.getLogger(StorageLocationServiceImpl.class);
    private static final String DELETED = "deleted";
    private static final Pattern EXTENSION = Pattern.compile("\\.([A-Za-z0-9]{1,10})$");
    /** The types a computer may not know by the name. */
    private static final Map<String, String> TYPES = Map.ofEntries(
            Map.entry("mp4", "video/mp4"), Map.entry("m4v", "video/mp4"), Map.entry("webm", "video/webm"),
            Map.entry("mov", "video/quicktime"), Map.entry("mkv", "video/x-matroska"), Map.entry("avi", "video/x-msvideo"),
            Map.entry("ogv", "video/ogg"), Map.entry("mp3", "audio/mpeg"), Map.entry("m4a", "audio/mp4"),
            Map.entry("wav", "audio/wav"), Map.entry("flac", "audio/flac"), Map.entry("ogg", "audio/ogg"),
            Map.entry("opus", "audio/ogg"), Map.entry("webp", "image/webp"));

    @Autowired
    private SettingService settingService;

    @Autowired
    private AdminGuard adminGuard;

    @Autowired
    private Configuration configuration;

    @Autowired
    private UserService userService;

    @Autowired
    private User currentUser;

    @Autowired
    private ResourceRepository resourceRepository;

    // it asks this service for the files of external resources
    @Autowired
    @Lazy
    private ResourceService resourceService;

    // ------------------------------------------------------------------------------------------------------------
    // administrators
    // ------------------------------------------------------------------------------------------------------------

    @Override
    @CommonTxReadOnly
    public List<StorageLocation> findAll() throws Exception {
        adminGuard.requireAdmin();
        return read();
    }

    @Override
    @CommonTx
    public StorageLocation save(StorageLocation location) throws Exception {
        adminGuard.requireAdmin();
        StorageLocation previous = location.id() == null ? null : find(location.id());
        if (location.id() != null && previous == null) {
            throw new IllegalArgumentException("The storage location doesn't exist");
        }
        if (location.mode() == null || previous != null && previous.mode() != location.mode()) {
            // the paths of the resources mean something else in the other mode
            throw new IllegalArgumentException("The mode of a storage location can't be changed");
        }
        StorageLocation saved = new StorageLocation(previous == null ? idFor(location) : previous.id(),
                StringUtils.trimToEmpty(location.name()), StringUtils.trimToEmpty(location.folder()), location.mode(),
                location.users() == null ? List.of() : location.users().stream().distinct().toList());
        if (saved.name().isEmpty()) {
            throw new StorageLocationException(Problem.NAME_MISSING);
        }
        if (read().stream().anyMatch(other -> !other.id().equals(saved.id()) && other.name().equalsIgnoreCase(saved.name()))) {
            throw new StorageLocationException(Problem.NAME_TAKEN);
        }
        boolean newFolder = previous == null || !previous.folder().equals(saved.folder());
        if (newFolder) {
            Problem problem = checkFolder(saved, true);
            if (problem != null) {
                throw new StorageLocationException(problem);
            }
            if (saved.mode() == Mode.MANAGED) {
                Files.writeString(Path.of(saved.folder()).resolve(MARKER), saved.id());
            }
        }

        AppSettings app = settingService.getOrCreateApp(AppSettings.class);
        // a new object: the extended attributes are written on save
        JsonObject all = app.getStorageLocations().deepCopy();
        JsonObject json = new JsonObject();
        json.addProperty("name", saved.name());
        json.addProperty("folder", saved.folder());
        json.addProperty("mode", saved.mode().name());
        JsonArray users = new JsonArray();
        saved.users().forEach(users::add);
        json.add("users", users);
        all.add(saved.id(), json);
        app.setStorageLocations(all);
        settingService.save(app);
        return saved;
    }

    @Override
    @CommonTx
    public void delete(String id) throws Exception {
        adminGuard.requireAdmin();
        AppSettings app = settingService.getOrCreateApp(AppSettings.class);
        JsonObject all = app.getStorageLocations().deepCopy();
        if (id != null && all.has(id)) {
            // kept, so that the same folder added again is the same location and its resources find their files
            all.getAsJsonObject(id).addProperty(DELETED, true);
            app.setStorageLocations(all);
            settingService.save(app);
        }
    }

    @Override
    @CommonTxReadOnly
    public Problem test(StorageLocation location) throws Exception {
        adminGuard.requireAdmin();
        StorageLocation saved = location.id() == null ? null : find(location.id());
        String folder = StringUtils.trimToEmpty(location.folder());
        return checkFolder(new StorageLocation(saved == null ? idFor(location) : saved.id(), location.name(), folder, location.mode(), location.users()),
                saved == null || !saved.folder().equals(folder));
    }

    @Override
    @CommonTxReadOnly
    public long countFilesInUse(String id) throws Exception {
        adminGuard.requireAdmin();
        return resourceRepository.findAllPaths().stream().filter(path -> path.startsWith(id + "/")).count();
    }

    @Override
    @CommonTxReadOnly
    public Path managedFolder(String id) throws Exception {
        adminGuard.requireAdmin();
        StorageLocation location = find(id);
        return location == null || location.mode() != Mode.MANAGED ? null : root(location);
    }

    /** The id for a new location: the one of a deleted location with the same folder, or a new one. */
    private String idFor(StorageLocation location) throws Exception {
        String folder = StringUtils.trimToEmpty(location.folder());
        for (StorageLocation deleted : read(true)) {
            if (deleted.mode() != location.mode()) {
                continue;
            }
            try {
                if (location.mode() == Mode.MANAGED ? deleted.id().equals(marker(Path.of(folder))) : deleted.folder().equals(folder)) {
                    return deleted.id();
                }
            } catch (InvalidPathException e) {
                // checkFolder refuses it
                break;
            }
        }
        return UUID.randomUUID().toString();
    }

    /**
     * @param newFolder whether the location gets this folder now: it is no mistake that the marker is missing
     */
    private Problem checkFolder(StorageLocation location, boolean newFolder) throws Exception {
        Path folder;
        try {
            folder = Path.of(location.folder());
        } catch (InvalidPathException e) {
            return Problem.FOLDER_MISSING;
        }
        if (!folder.isAbsolute()) {
            return Problem.FOLDER_NOT_ABSOLUTE;
        }
        if (!Files.isDirectory(folder)) {
            return Problem.FOLDER_MISSING;
        }
        Path real;
        try {
            real = folder.toRealPath();
            try (Stream<Path> children = Files.list(real)) {
                children.findFirst();
            }
        } catch (IOException | java.io.UncheckedIOException e) {
            return Problem.NOT_READABLE;
        }
        if (overlaps(real, applicationFolder())) {
            return Problem.PROTECTED_FOLDER;
        }
        for (StorageLocation other : read()) {
            // linked folders may overlap: nothing is deleted in them
            if (!other.id().equals(location.id()) && (other.mode() == Mode.MANAGED || location.mode() == Mode.MANAGED)
                    && overlaps(real, realOrPlain(Path.of(other.folder())))) {
                return Problem.OVERLAPS;
            }
        }
        if (location.mode() != Mode.MANAGED) {
            return null;
        }
        String marker = marker(real);
        if (marker != null && !marker.equals(location.id())) {
            return Problem.OTHER_LOCATION;
        }
        if (marker == null && !newFolder) {
            return Problem.NOT_MOUNTED;
        }
        try {
            Files.delete(Files.createTempFile(real, ".test-", ".tmp"));
        } catch (IOException e) {
            return Problem.NOT_WRITABLE;
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------------------
    // users
    // ------------------------------------------------------------------------------------------------------------

    @Override
    @CommonTxReadOnly
    public List<UserLocation> findForUser() throws Exception {
        User user = user(currentUser);
        List<UserLocation> locations = new ArrayList<>();
        for (StorageLocation location : read()) {
            if (mayUse(user, location)) {
                locations.add(new UserLocation(location.id(), location.name(), location.mode(), root(location) != null));
            }
        }
        return locations;
    }

    @Override
    @CommonTxReadOnly
    public boolean isAvailable(String locationId) throws Exception {
        StorageLocation location = find(locationId);
        return location != null && mayUse(user(currentUser), location) && root(location) != null;
    }

    @Override
    public boolean isAvailable(Resource resource) throws Exception {
        return resource != null && resource.getPath() != null && resourceService.getResourceFile(resource).isFile();
    }

    // no transaction of its own: the copy of a big file must not hold the write lock of the database
    @Override
    public Resource store(String locationId, InputStream content, String originalName, String mimeType, Class<?> clazz,
                          Long objectId) throws Exception {
        User user = user(currentUser);
        StorageLocation location = usable(locationId, user, Mode.MANAGED);
        Path root = availableRoot(location);
        Path folder = Files.createDirectories(root.resolve(user.getUuid()));
        if (!folder.toRealPath().equals(folder)) {
            throw new IOException("The folder of the user is a link");
        }
        String uuid = UUID.randomUUID().toString();
        Path part = folder.resolve(uuid + ".part");
        Path file = folder.resolve(uuid + extensionOf(originalName));
        try {
            long size = Files.copy(content, part);
            Files.move(part, file);
            return create(location.id() + "/" + user.getUuid() + "/" + file.getFileName(), originalName, mimeType, size, clazz, objectId);
        } catch (Exception | Error e) {
            // no resource points to it
            for (Path left : List.of(part, file)) {
                try {
                    Files.deleteIfExists(left);
                } catch (IOException failure) {
                    log.warn("The file {} of a failed upload was not deleted", left, failure);
                }
            }
            throw e;
        }
    }

    @Override
    public List<LocationFile> listFiles(String locationId, String folder) throws Exception {
        StorageLocation location = usable(locationId, user(currentUser), Mode.LINKED);
        Path root = availableRoot(location);
        List<String> parent = StringUtils.isEmpty(folder) ? List.of() : segments(folder);
        Path directory = parent.isEmpty() ? root : inside(root, parent);
        if (directory == null || !Files.isDirectory(directory)) {
            throw new IOException("The folder is not available");
        }
        String prefix = parent.isEmpty() ? "" : String.join("/", parent) + "/";
        List<LocationFile> files = new ArrayList<>();
        try (Stream<Path> children = Files.list(directory)) {
            for (Path child : (Iterable<Path>) children::iterator) {
                String name = child.getFileName().toString();
                // a name with a backslash (Linux) is refused as a path too
                if (name.startsWith(".") || name.indexOf('\\') >= 0) {
                    continue;
                }
                try {
                    Path real = child.toRealPath();
                    if (!real.startsWith(root)) {
                        continue;
                    }
                    BasicFileAttributes attributes = Files.readAttributes(real, BasicFileAttributes.class);
                    if (attributes.isDirectory() || attributes.isRegularFile()) {
                        files.add(new LocationFile(name, prefix + name, attributes.isDirectory(),
                                attributes.isDirectory() ? 0 : attributes.size(), attributes.lastModifiedTime().toMillis()));
                    }
                } catch (IOException e) {
                    // gone while listing, a broken link, or not readable
                    log.debug("{} of the storage location {} is left out", name, location.id(), e);
                }
            }
        }
        files.sort(Comparator.comparing(LocationFile::folder).reversed().thenComparing(LocationFile::name, String.CASE_INSENSITIVE_ORDER));
        return files;
    }

    @Override
    public Resource attach(String locationId, String path, Class<?> clazz, Long objectId) throws Exception {
        StorageLocation location = usable(locationId, user(currentUser), Mode.LINKED);
        List<String> segments = segments(path);
        Path file = inside(availableRoot(location), segments);
        if (file == null || !Files.isRegularFile(file) || !Files.isReadable(file)) {
            throw new IOException("The file is not available");
        }
        return create(location.id() + "/" + String.join("/", segments), segments.getLast(), null, Files.size(file), clazz, objectId);
    }

    @Override
    public Resource addReference(String path, String originalName, String mimeType, long size) throws Exception {
        if (segments(path).size() < 2) {
            throw new IllegalArgumentException("Not the path of an external file");
        }
        return create(path, originalName, mimeType, Math.max(0, size), null, null);
    }

    private Resource create(String path, String originalName, String mimeType, long size, Class<?> clazz, Long objectId) throws Exception {
        Resource resource = new Resource();
        resource.setExternal(true);
        resource.setPath(path);
        resource.setOriginalName(originalName);
        resource.setMimeType(StringUtils.isBlank(mimeType) ? typeOf(originalName) : mimeType);
        resource.setSize(size);
        if (clazz != null) {
            resource.setClazz(clazz.getName());
            resource.setObjectId(objectId);
        }
        return resourceService.save(resource);
    }

    @Override
    @CommonTxReadOnly
    public File resolve(Resource resource, User owner) throws Exception {
        if (resource == null || !resource.isExternal() || resource.getPath() == null) {
            return null;
        }
        List<String> segments;
        try {
            segments = segments(resource.getPath());
        } catch (IllegalArgumentException e) {
            return null;
        }
        StorageLocation location = segments.size() < 2 ? null : find(segments.getFirst());
        User user = user(owner);
        if (location == null || !mayUse(user, location)) {
            return null;
        }
        // a reference may come from an imported backup: a managed file is only its owner's
        if (location.mode() == Mode.MANAGED && !(segments.size() == 3 && segments.get(1).equals(user.getUuid()))) {
            return null;
        }
        Path root = root(location);
        try {
            Path file = root == null ? null : inside(root, segments.subList(1, segments.size()));
            return file != null && Files.isRegularFile(file) ? file.toFile() : null;
        } catch (IllegalArgumentException e) {
            log.warn("The file of the resource {} is out of its storage location", resource.getUuid());
            return null;
        }
    }

    // ------------------------------------------------------------------------------------------------------------
    // the locations and the rights
    // ------------------------------------------------------------------------------------------------------------

    private List<StorageLocation> read() throws Exception {
        return read(false);
    }

    private List<StorageLocation> read(boolean deleted) throws Exception {
        AppSettings app = settingService.find(AppSettings.class, null);
        List<StorageLocation> locations = new ArrayList<>();
        if (app != null) {
            for (Map.Entry<String, JsonElement> entry : app.getStorageLocations().entrySet()) {
                if (entry.getValue().isJsonObject() && entry.getValue().getAsJsonObject().has(DELETED) == deleted) {
                    JsonObject json = entry.getValue().getAsJsonObject();
                    List<String> users = new ArrayList<>();
                    json.getAsJsonArray("users").forEach(user -> users.add(user.getAsString()));
                    locations.add(new StorageLocation(entry.getKey(), json.get("name").getAsString(), json.get("folder").getAsString(),
                            Mode.valueOf(json.get("mode").getAsString()), List.copyOf(users)));
                }
            }
        }
        locations.sort(Comparator.comparing(StorageLocation::name, String.CASE_INSENSITIVE_ORDER));
        return locations;
    }

    private StorageLocation find(String id) throws Exception {
        return read().stream().filter(location -> location.id().equals(id)).findFirst().orElse(null);
    }

    /** The user as it is in the database: the one of the session has no uuid. */
    private User user(User user) throws Exception {
        return user == null || user.getId() == null ? null : userService.find(user.getId());
    }

    private static boolean mayUse(User user, StorageLocation location) {
        return user != null && !user.isDeleted() && location.users().contains(user.getUuid());
    }

    private StorageLocation usable(String id, User user, Mode mode) throws Exception {
        StorageLocation location = find(id);
        if (location == null || !mayUse(user, location)) {
            throw new SecurityException("The user may not use the storage location");
        }
        if (location.mode() != mode) {
            throw new IllegalArgumentException("The storage location is not " + mode.name().toLowerCase(Locale.ROOT));
        }
        return location;
    }

    // ------------------------------------------------------------------------------------------------------------
    // the paths
    // ------------------------------------------------------------------------------------------------------------

    private Path availableRoot(StorageLocation location) throws IOException {
        Path root = root(location);
        if (root == null) {
            throw new IOException("The storage location " + location.name() + " is not available");
        }
        return root;
    }

    /** The real path of the folder of the location, null when it is not available. */
    private Path root(StorageLocation location) {
        try {
            Path real = Path.of(location.folder()).toRealPath();
            if (!Files.isDirectory(real) || !Files.isReadable(real) || overlaps(real, applicationFolder())) {
                return null;
            }
            return location.mode() == Mode.MANAGED && !location.id().equals(marker(real)) ? null : real;
        } catch (IOException | InvalidPathException e) {
            return null;
        }
    }

    private static String marker(Path folder) {
        Path marker = folder.resolve(MARKER);
        try {
            // a location id is short, anything longer is no marker of ours
            return !Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) || Files.size(marker) > 1000 ? null
                    : Files.readString(marker, StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * The parts of a relative path with {@code /}.
     *
     * @throws IllegalArgumentException when it is absolute, or has an empty or hidden part, {@code ..} or a backslash
     */
    private static List<String> segments(String path) {
        if (path == null || path.indexOf('\\') >= 0 || path.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Not a path in a storage location");
        }
        List<String> segments = List.of(path.split("/", -1));
        for (String segment : segments) {
            // hidden files are not for the users, and it covers . and ..
            if (segment.isEmpty() || segment.startsWith(".")) {
                throw new IllegalArgumentException("Not a path in a storage location");
            }
        }
        return segments;
    }

    /**
     * The real path of what the parts name in the folder, null when there is nothing.
     *
     * @throws IllegalArgumentException when it is out of the folder (a link)
     */
    private static Path inside(Path root, List<String> segments) {
        Path real;
        try {
            Path path = root;
            for (String segment : segments) {
                path = path.resolve(segment);
            }
            real = path.toRealPath();
        } catch (IOException e) {
            return null;
        } catch (InvalidPathException e) {
            throw new IllegalArgumentException("Not a path in a storage location", e);
        }
        if (!real.startsWith(root)) {
            throw new IllegalArgumentException("The path leads out of the storage location");
        }
        return real;
    }

    private Path applicationFolder() {
        return realOrPlain(configuration.getFolder().toPath());
    }

    private static Path realOrPlain(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize();
        }
    }

    private static boolean overlaps(Path one, Path other) {
        return one.startsWith(other) || other.startsWith(one);
    }

    private static String extensionOf(String name) {
        var matcher = EXTENSION.matcher(StringUtils.defaultString(name));
        return matcher.find() ? "." + matcher.group(1) : "";
    }

    private static String typeOf(String name) {
        String extension = extensionOf(name).toLowerCase(Locale.ROOT);
        String type = extension.isEmpty() ? null : TYPES.get(extension.substring(1));
        if (type == null) {
            type = java.net.URLConnection.guessContentTypeFromName("file" + extension);
        }
        return StringUtils.defaultIfBlank(type, "application/octet-stream");
    }
}
