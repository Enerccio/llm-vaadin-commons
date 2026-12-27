package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.model.impl.Resource;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.ResourceGarbageService.ManagedLocation;
import com.github.enerccio.llm.commons.domain.service.ResourceGarbageService.StoredFile;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.LocationFile;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.Mode;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.Problem;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.StorageLocation;
import com.github.enerccio.llm.commons.domain.service.StorageLocationService.UserLocation;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * External files of resources in storage locations ({@link StorageLocationService}): the locations and the rights, what a path
 * may name, what happens to the files, and a location that is not mounted.
 */
class StorageLocationServiceTest extends PlatformTestBase {

    @Autowired
    private StorageLocationService locations;

    @Autowired
    private ResourceService resourceService;

    @Autowired
    private ResourceGarbageService garbageService;

    @Autowired
    private Configuration configuration;

    @TempDir
    Path disk;

    private User admin;
    private User user;

    @BeforeEach
    void setUp() throws Exception {
        user = createUser();
        admin = loginAdmin();
    }

    @AfterEach
    void removeLocations() throws Exception {
        // the database is shared by the tests
        loginAs(admin);
        for (StorageLocation location : locations.findAll()) {
            locations.delete(location.id());
        }
    }

    private Path folder(String name) throws IOException {
        return Files.createDirectories(disk.resolve(name));
    }

    private StorageLocation add(Mode mode, Path folder, User... users) throws Exception {
        loginAs(admin);
        return locations.save(new StorageLocation(null, uniqueName("location"), folder.toString(), mode,
                Stream.of(users).map(User::getUuid).toList()));
    }

    private Resource store(StorageLocation location, String content) throws Exception {
        return locations.store(location.id(), stream(content), "clip.mp4", null);
    }

    private static InputStream stream(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    private Problem problemOf(Mode mode, String folder) throws Exception {
        StorageLocation location = new StorageLocation(null, uniqueName("bad"), folder, mode, List.of());
        Problem problem = locations.test(location);
        if (problem != null) {
            assertThatThrownBy(() -> locations.save(location)).isInstanceOfSatisfying(StorageLocationException.class,
                    e -> assertThat(e.getProblem()).isEqualTo(problem));
        }
        return problem;
    }

    // --- the locations ---

    @Test
    void onlyAdministratorsManageLocations() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        loginAs(user);

        assertThatThrownBy(() -> locations.findAll()).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> locations.save(location)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> locations.delete(location.id())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> locations.test(location)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> locations.countFilesInUse(location.id())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> locations.managedFolder(location.id())).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> garbageService.managedLocations()).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> garbageService.listFiles(new ManagedLocation(location.id(), "x"))).isInstanceOf(SecurityException.class);
    }

    @Test
    void foldersThatCanNotBeUsedAreRefused() throws Exception {
        Path videos = folder("videos");
        add(Mode.MANAGED, videos);

        assertThat(problemOf(Mode.LINKED, "relative/path")).isEqualTo(Problem.FOLDER_NOT_ABSOLUTE);
        assertThat(problemOf(Mode.LINKED, disk.resolve("missing").toString())).isEqualTo(Problem.FOLDER_MISSING);
        assertThat(problemOf(Mode.LINKED, configuration.getFolder().getAbsolutePath())).isEqualTo(Problem.PROTECTED_FOLDER);
        assertThat(problemOf(Mode.LINKED, configuration.getDataFolder().getAbsolutePath())).isEqualTo(Problem.PROTECTED_FOLDER);
        assertThat(problemOf(Mode.LINKED, "/")).isEqualTo(Problem.PROTECTED_FOLDER);
        // a link to the folder of the application is the folder
        Path link = Files.createSymbolicLink(disk.resolve("link"), configuration.getFolder().toPath().toAbsolutePath());
        assertThat(problemOf(Mode.LINKED, link.toString())).isEqualTo(Problem.PROTECTED_FOLDER);
        assertThat(problemOf(Mode.LINKED, folder("videos/inside").toString())).isEqualTo(Problem.OVERLAPS);
        assertThat(problemOf(Mode.MANAGED, disk.toString())).isEqualTo(Problem.OVERLAPS);

        Path other = folder("other");
        Files.writeString(other.resolve(StorageLocationService.MARKER), "the location of another installation");
        assertThat(problemOf(Mode.MANAGED, other.toString())).isEqualTo(Problem.OTHER_LOCATION);
        assertThat(problemOf(Mode.MANAGED, folder("free").toString())).isNull();
        assertThat(folder("free")).isEmptyDirectory();
    }

    @Test
    void linkedFoldersMayOverlapAndNamesAreUnique() throws Exception {
        StorageLocation location = add(Mode.LINKED, folder("movies"));
        add(Mode.LINKED, folder("movies/2026"));

        assertThatThrownBy(() -> locations.save(new StorageLocation(null, location.name().toUpperCase(), folder("x").toString(), Mode.LINKED, List.of())))
                .isInstanceOfSatisfying(StorageLocationException.class, e -> assertThat(e.getProblem()).isEqualTo(Problem.NAME_TAKEN));
        assertThatThrownBy(() -> locations.save(new StorageLocation(null, " ", folder("x").toString(), Mode.LINKED, List.of())))
                .isInstanceOfSatisfying(StorageLocationException.class, e -> assertThat(e.getProblem()).isEqualTo(Problem.NAME_MISSING));
        assertThatThrownBy(() -> locations.save(new StorageLocation(location.id(), location.name(), location.folder(), Mode.MANAGED, List.of())))
                .isInstanceOf(IllegalArgumentException.class);
        // nothing is written into a linked folder
        assertThat(Files.exists(Path.of(location.folder()).resolve(StorageLocationService.MARKER))).isFalse();
    }

    @Test
    void usersSeeTheirLocationsOnly() throws Exception {
        StorageLocation mine = add(Mode.MANAGED, folder("mine"), user);
        StorageLocation others = add(Mode.MANAGED, folder("others"), createUser());
        StorageLocation linked = add(Mode.LINKED, folder("linked"), createUser());
        loginAs(user);

        assertThat(locations.findForUser()).containsExactly(new UserLocation(mine.id(), mine.name(), Mode.MANAGED, true));
        assertThat(locations.isAvailable(mine.id())).isTrue();
        assertThat(locations.isAvailable(others.id())).isFalse();
        assertThatThrownBy(() -> store(others, "x")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> locations.listFiles(linked.id(), null)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> locations.attach(linked.id(), "a.mp4")).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> store(new StorageLocation("no such", "", "", Mode.MANAGED, List.of()), "x")).isInstanceOf(SecurityException.class);

        // an administrator has no right of their own
        loginAs(admin);
        assertThat(locations.findForUser()).isEmpty();
    }

    // --- managed ---

    @Test
    void uploadIsStoredInTheFolderOfTheUser() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        loginAs(user);

        Resource resource = locations.store(location.id(), stream("a big video"), "My clip.MP4", null, User.class, user.getId());

        assertThat(resource.isExternal()).isTrue();
        assertThat(resource.getPath()).matches(location.id() + "/" + user.getUuid() + "/[0-9a-f-]{36}\\.MP4");
        assertThat(resource.getMimeType()).isEqualTo("video/mp4");
        assertThat(resource.getSize()).isEqualTo("a big video".length());
        assertThat(resource.getHash()).isNull();
        assertThat(resource.getClazz()).isEqualTo(User.class.getName());
        Resource read = resourceService.findForUser(resource.getUuid());
        assertThat(read.isExternal()).isTrue();
        assertThat(resourceService.getResourceFile(read)).hasContent("a big video")
                .hasParent(disk.toRealPath().resolve("videos").resolve(user.getUuid()).toFile());
        assertThat(resourceService.getResourceData(read)).asString().isEqualTo("a big video");
        assertThat(locations.isAvailable(read)).isTrue();
    }

    @Test
    void failedUploadLeavesNothing() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        loginAs(user);
        InputStream broken = new InputStream() {
            private int left = 100;

            @Override
            public int read() throws IOException {
                // it stays broken: the bulk read hides an error after the first byte
                if (left == 0) {
                    throw new IOException("The connection is gone");
                }
                left--;
                return 1;
            }
        };

        assertThatThrownBy(() -> locations.store(location.id(), broken, "clip.mp4", null)).isInstanceOf(IOException.class);

        assertThat(disk.resolve("videos").resolve(user.getUuid())).isEmptyDirectory();
        assertThat(resourceService.countForUser()).isZero();
    }

    @Test
    void nameOfAnUploadNeverNamesTheFile() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        loginAs(user);

        Resource resource = locations.store(location.id(), stream("x"), "../../evil.mp4/..%2f", "video/mp4");

        assertThat(resource.getPath()).matches(location.id() + "/" + user.getUuid() + "/[0-9a-f-]{36}");
        assertThat(resourceService.getResourceFile(resource)).exists();
    }

    @Test
    void equalUploadIntoTheDataFolderDoesNotUseTheExternalFile() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        loginAs(user);
        Resource external = store(location, "the same content");

        Resource internal = resourceService.upload("a.txt", "the same content".getBytes(StandardCharsets.UTF_8), "text/plain");

        assertThat(internal.isExternal()).isFalse();
        assertThat(internal.getPath()).isNotEqualTo(external.getPath()).doesNotContain("/");
        assertThat(resourceService.getResourceFile(internal)).hasParent(configuration.getResourcesFolder(user)).exists();
    }

    @Test
    void copySharesTheFileAndReplacingLeavesIt() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        loginAs(user);
        Resource resource = store(location, "original");
        Resource copy = resourceService.copy(resource);
        assertThat(copy.isExternal()).isTrue();
        assertThat(copy.getPath()).isEqualTo(resource.getPath());

        Resource replaced = resourceService.replace(copy, "note.txt", "new".getBytes(StandardCharsets.UTF_8), "text/plain");

        assertThat(replaced.isExternal()).isFalse();
        assertThat(resourceService.getResourceFile(replaced)).hasContent("new").hasParent(configuration.getResourcesFolder(user));
        assertThat(resourceService.getResourceFile(resourceService.findForUser(resource.getUuid()))).hasContent("original");
    }

    @Test
    void lostRightMakesTheFilesUnavailable() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        loginAs(user);
        Resource resource = store(location, "content");

        loginAs(admin);
        locations.save(new StorageLocation(location.id(), location.name(), location.folder(), location.mode(), List.of()));
        loginAs(user);

        assertThat(locations.isAvailable(resource)).isFalse();
        assertThat(resourceService.getResourceFile(resource)).doesNotExist();
        assertThatThrownBy(() -> resourceService.getResourceData(resource)).isInstanceOf(IOException.class);
    }

    // --- the clean-up ---

    @Test
    void cleanupDeletesOnlyOldManagedFilesNothingUses() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        loginAs(user);
        Resource used = store(location, "used");
        Resource trashed = store(location, "trashed");
        resourceService.softDelete(List.of(trashed.getUuid()));
        Path usedFile = resourceService.getResourceFile(used).toPath();
        Path mine = usedFile.getParent();
        Path unused = old(Files.writeString(mine.resolve("11111111-2222-3333-4444-555555555555.mp4"), "unused"));
        Path running = Files.writeString(mine.resolve("11111111-2222-3333-4444-666666666666.part"), "running upload");
        Path foreign = old(Files.writeString(mine.resolve("notes.txt"), "not ours"));
        Path beside = old(Files.writeString(folder("videos/family").resolve("11111111-2222-3333-4444-555555555555.mp4"), "not ours"));
        old(usedFile);
        old(mine.resolve(Path.of(trashed.getPath()).getFileName()));

        loginAs(admin);
        ManagedLocation managed = new ManagedLocation(location.id(), location.name());
        assertThat(garbageService.managedLocations()).containsExactly(managed);
        List<StoredFile> files = garbageService.listFiles(managed);
        assertThat(files).hasSize(4);
        List<StoredFile> found = garbageService.findUnused(files);
        assertThat(found).extracting(StoredFile::name).containsExactly(user.getUuid() + "/" + unused.getFileName());
        assertThat(garbageService.getFile(found.getFirst())).hasContent("unused");

        // whatever is asked, what is used or too young stays
        assertThat(garbageService.delete(files)).isEqualTo(new ResourceGarbageService.DeleteResult(1, 3, "unused".length()));

        assertThat(unused).doesNotExist();
        assertThat(List.of(usedFile, running, foreign, beside, mine.resolve(Path.of(trashed.getPath()).getFileName()))).allMatch(Files::exists);
    }

    @Test
    void cleanupRefusesPathsOutOfTheLocation() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        Files.writeString(disk.resolve("secret"), "secret");
        for (String name : List.of("../secret", "/etc/hosts", user.getUuid() + "/../../secret", StorageLocationService.MARKER)) {
            StoredFile file = new StoredFile(location.id(), ResourceGarbageService.EXTERNAL, name, 0, 0);
            assertThatThrownBy(() -> garbageService.getFile(file)).as(name).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> garbageService.delete(List.of(file))).as(name).isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(disk.resolve("secret")).exists();
    }

    @Test
    void cleanupNeverLooksAtLinkedLocations() throws Exception {
        Path movies = folder("movies/11111111-2222-3333-4444-555555555555");
        Path movie = old(Files.writeString(movies.resolve("11111111-2222-3333-4444-555555555555.mp4"), "movie"));
        StorageLocation location = add(Mode.LINKED, folder("movies"), user);
        StoredFile file = new StoredFile(location.id(), ResourceGarbageService.EXTERNAL,
                "11111111-2222-3333-4444-555555555555/11111111-2222-3333-4444-555555555555.mp4", 5, 0);

        assertThat(garbageService.managedLocations()).isEmpty();
        assertThat(garbageService.listFiles(new ManagedLocation(location.id(), location.name()))).isEmpty();
        assertThat(garbageService.delete(List.of(file)).deleted()).isZero();
        assertThatThrownBy(() -> garbageService.getFile(file)).isInstanceOf(IOException.class);
        assertThat(movie).exists();
    }

    private static Path old(Path file) throws IOException {
        return Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() - 2 * ResourceGarbageService.EXTERNAL_GRACE_MILLIS));
    }

    // --- not mounted ---

    @Test
    void unmountedLocationIsUnavailableAndNotCleaned() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        loginAs(user);
        Resource resource = store(location, "content");
        Path file = resourceService.getResourceFile(resource).toPath();
        Path unused = old(Files.writeString(file.resolveSibling("11111111-2222-3333-4444-555555555555.mp4"), "unused"));
        loginAs(admin);
        ManagedLocation managed = new ManagedLocation(location.id(), location.name());
        List<StoredFile> scanned = garbageService.findUnused(garbageService.listFiles(managed));
        assertThat(scanned).hasSize(1);

        // the folder is gone, then an empty mount point
        Path videos = disk.resolve("videos");
        Files.move(videos, disk.resolve("unplugged"));
        for (Problem problem : List.of(Problem.FOLDER_MISSING, Problem.NOT_MOUNTED)) {
            loginAs(admin);
            assertThat(locations.test(location)).isEqualTo(problem);
            assertThat(garbageService.managedLocations()).isEmpty();
            assertThat(garbageService.listFiles(managed)).isEmpty();
            assertThat(garbageService.delete(scanned).deleted()).isZero();
            // the users can be changed all the same
            locations.save(new StorageLocation(location.id(), location.name(), location.folder(), location.mode(), location.users()));

            loginAs(user);
            assertThat(locations.findForUser()).extracting(UserLocation::available).containsExactly(false);
            assertThat(locations.isAvailable(resource)).isFalse();
            assertThatThrownBy(() -> store(location, "x")).isInstanceOf(IOException.class);
            assertThat(resourceService.findForUser(resource.getUuid())).isNotNull();
            assertThat(resourceService.copy(resource).getPath()).isEqualTo(resource.getPath());
            folder("videos");
        }
        assertThat(videos).isEmptyDirectory();

        Files.delete(videos);
        Files.move(disk.resolve("unplugged"), videos);
        assertThat(locations.isAvailable(resource)).isTrue();
        assertThat(unused).exists();
    }

    @Test
    void movedFolderAndRemovedLocationFindTheirFilesAgain() throws Exception {
        StorageLocation location = add(Mode.MANAGED, folder("videos"), user);
        loginAs(user);
        Resource resource = store(location, "content");

        Path moved = Files.move(disk.resolve("videos"), disk.resolve("moved"));
        loginAs(admin);
        assertThat(locations.countFilesInUse(location.id())).isEqualTo(1);
        locations.save(new StorageLocation(location.id(), "Moved", moved.toString(), location.mode(), location.users()));
        loginAs(user);
        assertThat(resourceService.getResourceFile(resource)).hasContent("content");

        loginAs(admin);
        locations.delete(location.id());
        assertThat(locations.findAll()).isEmpty();
        loginAs(user);
        assertThat(locations.isAvailable(resource)).isFalse();

        assertThat(add(Mode.MANAGED, moved, user).id()).isEqualTo(location.id());
        loginAs(user);
        assertThat(resourceService.getResourceFile(resource)).hasContent("content");
    }

    // --- linked ---

    @Test
    void linkedFilesAreListedAndReferenced() throws Exception {
        Path movies = folder("movies");
        Files.writeString(folder("movies/trip").resolve("sea.webm"), "sea");
        Files.writeString(movies.resolve("b.mp4"), "movie b");
        Files.writeString(movies.resolve("a.mp4"), "movie a");
        Files.writeString(movies.resolve(".hidden"), "hidden");
        StorageLocation location = add(Mode.LINKED, movies, user);
        loginAs(user);

        assertThat(locations.listFiles(location.id(), null)).extracting(LocationFile::path).containsExactly("trip", "a.mp4", "b.mp4");
        assertThat(locations.listFiles(location.id(), "trip")).singleElement().satisfies(file -> {
            assertThat(file.path()).isEqualTo("trip/sea.webm");
            assertThat(file.folder()).isFalse();
            assertThat(file.size()).isEqualTo(3);
        });

        Resource resource = locations.attach(location.id(), "trip/sea.webm", User.class, user.getId());
        assertThat(resource.getPath()).isEqualTo(location.id() + "/trip/sea.webm");
        assertThat(resource.getOriginalName()).isEqualTo("sea.webm");
        assertThat(resource.getMimeType()).isEqualTo("video/webm");
        assertThat(resourceService.getResourceFile(resource)).hasContent("sea");
        assertThatThrownBy(() -> store(location, "x")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> locations.attach(location.id(), "trip")).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> locations.attach(location.id(), "missing.mp4")).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> locations.listFiles(location.id(), "missing")).isInstanceOf(IOException.class);
    }

    @Test
    void pathsOutOfTheLocationAreRefused() throws Exception {
        Path secret = Files.writeString(disk.resolve("secret.key"), "secret");
        Path movies = folder("movies");
        StorageLocation location = add(Mode.LINKED, movies, user);
        loginAs(user);

        for (String path : List.of("../secret.key", "trip/../../secret.key", secret.toString(), "/etc/hosts", "", "a//b", "./a", "..",
                "..\\secret.key", ".hidden", "a\0b")) {
            assertThatThrownBy(() -> locations.attach(location.id(), path)).as(path).isInstanceOf(IllegalArgumentException.class);
            if (!path.isEmpty()) {
                assertThatThrownBy(() -> locations.listFiles(location.id(), path)).as(path).isInstanceOf(IllegalArgumentException.class);
            }
            assertThat(unavailable(location.id() + "/" + path)).as(path).isTrue();
        }
        assertThat(unavailable(secret.toString())).isTrue();
        assertThat(unavailable("../" + location.id() + "/secret.key")).isTrue();
        assertThat(unavailable(location.id())).isTrue();
    }

    @Test
    void linksOutOfTheLocationAreRefused() throws Exception {
        Path secret = Files.writeString(disk.resolve("secret.key"), "secret");
        Path outside = folder("outside");
        Files.writeString(outside.resolve("private.mp4"), "private");
        Path movies = folder("movies");
        Files.writeString(movies.resolve("real.mp4"), "real");
        Files.createSymbolicLink(movies.resolve("inside.mp4"), movies.resolve("real.mp4"));
        Files.createSymbolicLink(movies.resolve("file.mp4"), secret);
        Files.createSymbolicLink(movies.resolve("folder"), outside);
        Files.createSymbolicLink(movies.resolve("broken.mp4"), disk.resolve("nothing"));
        StorageLocation location = add(Mode.LINKED, movies, user);
        loginAs(user);

        assertThat(locations.listFiles(location.id(), null)).extracting(LocationFile::name).containsExactly("inside.mp4", "real.mp4");
        assertThat(resourceService.getResourceFile(locations.attach(location.id(), "inside.mp4"))).hasContent("real");
        for (String path : List.of("file.mp4", "folder/private.mp4")) {
            assertThatThrownBy(() -> locations.attach(location.id(), path)).as(path).isInstanceOf(IllegalArgumentException.class);
            assertThat(unavailable(location.id() + "/" + path)).as(path).isTrue();
        }
        assertThatThrownBy(() -> locations.listFiles(location.id(), "folder")).isInstanceOf(IllegalArgumentException.class);

        // a file that becomes a link after it was attached
        Resource resource = locations.attach(location.id(), "real.mp4");
        Files.delete(movies.resolve("real.mp4"));
        Files.createSymbolicLink(movies.resolve("real.mp4"), secret);
        assertThat(resourceService.getResourceFile(resource)).doesNotExist();
    }

    /** Whether a stored path that no method of the service would write names no file. */
    private boolean unavailable(String path) throws Exception {
        Resource resource = new Resource();
        resource.setExternal(true);
        resource.setPath(path);
        return !resourceService.getResourceFile(resource).exists();
    }

    // --- references of an export ---

    @Test
    void referenceIsFoundOnlyByAUserWhoMayUseTheFile() throws Exception {
        User other = createUser();
        StorageLocation managed = add(Mode.MANAGED, folder("videos"), user, other);
        StorageLocation linked = add(Mode.LINKED, folder("movies"), user);
        Files.writeString(disk.resolve("movies/a.mp4"), "movie");
        loginAs(user);
        Resource stored = store(managed, "mine");

        Resource again = locations.addReference(stored.getPath(), "clip.mp4", "video/mp4", 4);
        assertThat(again.getUuid()).isNotEqualTo(stored.getUuid());
        assertThat(resourceService.getResourceFile(again)).hasContent("mine");
        assertThat(locations.isAvailable(locations.addReference(linked.id() + "/a.mp4", "a.mp4", null, 5))).isTrue();
        // of another installation
        assertThat(locations.isAvailable(locations.addReference("elsewhere/a.mp4", "a.mp4", null, 5))).isFalse();
        for (String path : List.of("/etc/hosts", "x", managed.id() + "/../secret.key")) {
            assertThatThrownBy(() -> locations.addReference(path, "a", null, 1)).as(path).isInstanceOf(IllegalArgumentException.class);
        }

        // the file of somebody else, named by a backup of theirs
        loginAs(other);
        assertThat(locations.isAvailable(locations.addReference(stored.getPath(), "clip.mp4", "video/mp4", 4))).isFalse();
        assertThat(locations.isAvailable(locations.addReference(linked.id() + "/a.mp4", "a.mp4", null, 5))).isFalse();
    }
}
