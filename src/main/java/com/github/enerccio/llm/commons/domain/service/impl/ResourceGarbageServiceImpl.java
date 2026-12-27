package com.github.enerccio.llm.commons.domain.service.impl;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.repository.ResourceRepository;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.service.ResourceGarbageService;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.github.enerccio.llm.commons.domain.traits.NoTx;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The implementation of {@link com.github.enerccio.llm.commons.domain.service.ResourceGarbageService}. */
public class ResourceGarbageServiceImpl implements ResourceGarbageService {

    private static final Logger log = LoggerFactory.getLogger(ResourceGarbageServiceImpl.class);

    private static final String UUID_PATTERN = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final Pattern UUID_NAME = Pattern.compile(UUID_PATTERN);
    /** {@code <uuid of the user>/<uuid>.<extension>}, how {@code StorageLocationService.store} names a file. */
    private static final Pattern STORED_NAME = Pattern.compile(UUID_PATTERN + "/" + UUID_PATTERN + "(\\.[A-Za-z0-9]{1,10})?");

    @Autowired
    private AdminGuard adminGuard;

    @Autowired
    private Configuration configuration;

    @Autowired
    private ResourceRepository resourceRepository;

    /** An application without the bean has no external files. */
    @Autowired(required = false)
    private StorageLocationService storageLocationService;

    @Override
    @NoTx
    public List<String> userFolders() throws Exception {
        adminGuard.requireAdmin();
        File[] folders = configuration.getDataFolder().listFiles(f -> Files.isDirectory(f.toPath(), LinkOption.NOFOLLOW_LINKS));
        List<String> names = new ArrayList<>();
        if (folders != null) {
            for (File folder : folders) {
                names.add(folder.getName());
            }
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    @Override
    @NoTx
    public List<StoredFile> listFiles(String userFolder) throws Exception {
        adminGuard.requireAdmin();
        List<StoredFile> files = new ArrayList<>();
        for (String kind : List.of(IMAGES, RESOURCES)) {
            list(folderOf(userFolder, kind), userFolder, kind, "", files);
        }
        files.sort(Comparator.comparing(StoredFile::path, String.CASE_INSENSITIVE_ORDER));
        return files;
    }

    /** Adds the files directly in the folder, links are ignored. */
    private static void list(Path folder, String userFolder, String kind, String prefix, List<StoredFile> files) throws IOException {
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (Stream<Path> children = Files.list(folder)) {
            for (Path child : (Iterable<Path>) children::iterator) {
                BasicFileAttributes attributes;
                try {
                    attributes = Files.readAttributes(child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (IOException e) {
                    // gone while listing
                    continue;
                }
                if (attributes.isRegularFile()) {
                    files.add(new StoredFile(userFolder, kind, prefix + child.getFileName(), attributes.size(),
                            attributes.lastModifiedTime().toMillis()));
                }
            }
        }
    }

    @Override
    @NoTx
    public List<ManagedLocation> managedLocations() throws Exception {
        adminGuard.requireAdmin();
        List<ManagedLocation> locations = new ArrayList<>();
        if (storageLocationService != null) {
            for (StorageLocationService.StorageLocation location : storageLocationService.findAll()) {
                if (storageLocationService.managedFolder(location.id()) != null) {
                    locations.add(new ManagedLocation(location.id(), location.name()));
                }
            }
        }
        return locations;
    }

    @Override
    @NoTx
    public List<StoredFile> listFiles(ManagedLocation location) throws Exception {
        adminGuard.requireAdmin();
        List<StoredFile> files = new ArrayList<>();
        Path root = storageLocationService == null ? null : storageLocationService.managedFolder(location.id());
        if (root != null) {
            // only the folders the application makes (a uuid of a user), whatever else is in the folder is not ours
            try (Stream<Path> folders = Files.list(root)) {
                for (Path folder : (Iterable<Path>) folders::iterator) {
                    String user = folder.getFileName().toString();
                    if (UUID_NAME.matcher(user).matches()) {
                        list(folder, location.id(), EXTERNAL, user + "/", files);
                    }
                }
            }
        }
        files.removeIf(file -> !STORED_NAME.matcher(file.name()).matches());
        files.sort(Comparator.comparing(StoredFile::path, String.CASE_INSENSITIVE_ORDER));
        return files;
    }

    @Override
    @CommonTxReadOnly
    public List<StoredFile> findUnused(Collection<StoredFile> files) throws Exception {
        adminGuard.requireAdmin();
        Set<String> used = resourceRepository.findAllPaths();
        List<StoredFile> unused = new ArrayList<>();
        for (StoredFile file : files) {
            if (!used.contains(pathInResource(file)) && !isYoung(file, file.lastModified())) {
                unused.add(file);
            }
        }
        return unused;
    }

    @Override
    @NoTx
    public File getFile(StoredFile file) throws Exception {
        adminGuard.requireAdmin();
        Path path = resolve(file);
        if (path == null) {
            throw new IOException("The storage location is not available");
        }
        return path.toFile();
    }

    @Override
    @NoTx
    public void writeZip(Collection<StoredFile> files, OutputStream out) throws Exception {
        adminGuard.requireAdmin();
        ZipOutputStream zip = new ZipOutputStream(out);
        for (StoredFile file : files) {
            Path path = resolve(file);
            if (path == null || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            ZipEntry entry = new ZipEntry(file.path());
            entry.setTime(Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis());
            zip.putNextEntry(entry);
            try (InputStream in = Files.newInputStream(path)) {
                in.transferTo(zip);
            }
            zip.closeEntry();
        }
        zip.finish();
    }

    @Override
    @CommonTxReadOnly
    public DeleteResult delete(Collection<StoredFile> files) throws Exception {
        adminGuard.requireAdmin();
        // read again: a resource may have been uploaded or restored since the scan
        Set<String> used = resourceRepository.findAllPaths();
        int deleted = 0;
        int skipped = 0;
        long bytes = 0;
        for (StoredFile file : files) {
            Path path = resolve(file);
            // no path: the storage location is not available any more
            if (path == null || used.contains(pathInResource(file)) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                    || isYoung(file, Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis())) {
                skipped++;
                continue;
            }
            try {
                long size = Files.size(path);
                if (Files.deleteIfExists(path)) {
                    deleted++;
                    bytes += size;
                    continue;
                }
            } catch (IOException e) {
                log.warn("Failed to delete unused resource file {}", path, e);
            }
            skipped++;
        }
        log.info("Resource garbage collection deleted {} files ({} bytes), skipped {}", deleted, bytes, skipped);
        return new DeleteResult(deleted, skipped, bytes);
    }

    /** What {@code Resource.getPath()} of a resource with the file is. */
    private static String pathInResource(StoredFile file) {
        return EXTERNAL.equals(file.kind()) ? file.userFolder() + "/" + file.name() : file.name();
    }

    private static boolean isYoung(StoredFile file, long lastModified) {
        return EXTERNAL.equals(file.kind()) && AppClock.now().getTime() - lastModified < EXTERNAL_GRACE_MILLIS;
    }

    private Path folderOf(String userFolder, String kind) {
        if (!isPlainName(userFolder) || !(IMAGES.equals(kind) || RESOURCES.equals(kind))) {
            throw new IllegalArgumentException("Not a resource folder: " + userFolder + "/" + kind);
        }
        return configuration.getDataFolder().toPath().toAbsolutePath().normalize().resolve(userFolder).resolve(kind);
    }

    /**
     * The file is named by the client side (the table keeps what the scan returned), so it is checked to be in one of the
     * resource folders and not to leave them.
     *
     * @return the path, null when the storage location of an external file is not available
     */
    private Path resolve(StoredFile file) throws Exception {
        if (file != null && EXTERNAL.equals(file.kind())) {
            if (file.name() == null || !STORED_NAME.matcher(file.name()).matches()) {
                throw new IllegalArgumentException("Not a file of a storage location");
            }
            Path root = storageLocationService == null ? null : storageLocationService.managedFolder(file.userFolder());
            Path path = root == null ? null : root.resolve(file.name());
            // the folder of the user must not be a link
            return path == null || !Files.isDirectory(path.getParent(), LinkOption.NOFOLLOW_LINKS) ? null : path;
        }
        if (file == null || !isPlainName(file.name())) {
            throw new IllegalArgumentException("Not a resource file");
        }
        return folderOf(file.userFolder(), file.kind()).resolve(file.name());
    }

    private static boolean isPlainName(String name) {
        return name != null && !name.isEmpty() && !name.equals(".") && !name.equals("..")
                && name.indexOf('/') < 0 && name.indexOf('\\') < 0 && name.indexOf('\0') < 0;
    }
}
