package com.github.enerccio.llm.commons.domain.service.agent;

import org.apache.commons.lang3.StringUtils;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.locks.Lock;
import java.util.function.Predicate;

/**
 * The files an agent sees: one tree of {@link VirtualPath}s over a few {@link VirtualMount}s. The workspace of the
 * agent is the root, and other mounts (read only ones such as a {@link ListOnlyMount} or a {@link TextFileMount}) can be
 * put next to it at the root with {@link #mount}. This is the only thing the file tools of the model hold; there is no way
 * from here to a {@code File} or a {@code Path} that is returned, and nothing outside the mounts can be named.
 * <pre>
 * model's text -> VirtualPath.parse -> mount (the cage: names checked on the disk) -> real path (never returned)
 * </pre>
 * Created per run (or per look of the user at the workspace) by the application (for example the
 * {@code AgentVirtualFileSystemService}); cheap, and the instances of one workspace share its lock.
 * <p>
 * A view can hide paths ({@link #hiding}): for it they are not there (not listed, not walked, not read), nothing can be
 * written over them, and a folder with something hidden in it is not deleted, moved or copied whole. An application keeps
 * some files from some models this way. A {@link Listener} ({@link #listening}) is told of every change made through the
 * view, under the lock of the workspace, so what the application keeps about the paths follows them. What is hidden is
 * asked under that lock too, right before a change: a path the application hides while it holds the lock is not written
 * by a change that waited for it.
 */
public final class VirtualFileSystem {

    private final WorkspaceMount workspace;
    private final Map<VirtualPath, VirtualMount> mounts = new LinkedHashMap<>();
    private final WorkspaceLimits limits;
    // when not null, the only folder that can be changed (the rest reads as usual)
    private final VirtualPath writeScope;
    // the paths this view does not show (with what is below them), null for none
    private final Predicate<VirtualPath> hidden;
    // told of every change made through this view, null for none
    private final Listener listener;
    // the lock of the workspace, held around a change and its listener
    private final Lock lock;
    // reads documents (a PDF) as text for readText, null for none
    private final DocumentReader documents;

    /**
     * Reads a document that is not text (a PDF) as text, so the file functions read and search it as a text file
     * ({@link #withDocuments}). An application converts it, best once, into a file it keeps (a cache keyed by the content).
     */
    public interface DocumentReader {

        /** Whether the file is a document this reader reads; asked with its entry, before anything is read. */
        boolean reads(VirtualPath file);

        /**
         * The text of the document; it may be longer than a text file may be.
         *
         * @param files the file system, whose {@link #open} streams the document
         * @throws VirtualFileException when it can't be read (a message for the model)
         */
        String text(VirtualFileSystem files, VirtualPath file);
    }

    /**
     * Told of the changes made through a file system ({@link #listening}), after each one succeeded and while the lock of
     * the workspace is held: what the application keeps about paths (a mark on a file) changes with them. The paths are
     * as they were given, in their case. A listener must not change the files itself. It runs on the thread that made the
     * change and holds up every other change of the workspace: it is short, does not wait for anything (a model, a
     * user), and takes no lock (the write lock of the database with a read-write transaction among them) that another
     * thread may hold while it waits to change this workspace, or the two wait for each other for good.
     */
    public interface Listener {

        /** A file was written whole, appended to, or created (text, image or zip file). */
        default void written(VirtualPath file) {
        }

        /** A folder was created, by {@link #createFolder} or as the target of {@link #unzip}. */
        default void created(VirtualPath folder) {
        }

        /** A file or folder was moved, with what is below it. */
        default void moved(VirtualPath from, VirtualPath to) {
        }

        /** A file or folder was copied, with what is below it. */
        default void copied(VirtualPath from, VirtualPath to) {
        }

        /** A file or folder was deleted, with what was below it. */
        default void deleted(VirtualPath path) {
        }

        /** Everything in the workspace was deleted or replaced ({@link #clearWorkspace()}, {@link #restoreWorkspace}, {@link #copyWorkspaceFrom}). */
        default void cleared() {
        }
    }

    private VirtualFileSystem(WorkspaceMount workspace, WorkspaceLimits limits, Lock lock) {
        this(workspace, limits, null, null, null, lock, null);
    }

    private VirtualFileSystem(WorkspaceMount workspace, WorkspaceLimits limits, VirtualPath writeScope, Predicate<VirtualPath> hidden,
                              Listener listener, Lock lock, DocumentReader documents) {
        this.workspace = workspace;
        this.limits = limits;
        this.writeScope = writeScope;
        this.hidden = hidden;
        this.listener = listener;
        this.lock = lock;
        this.documents = documents;
    }

    private VirtualFileSystem copyWith(VirtualPath writeScope, Predicate<VirtualPath> hidden, Listener listener) {
        return copyWith(writeScope, hidden, listener, documents);
    }

    private VirtualFileSystem copyWith(VirtualPath writeScope, Predicate<VirtualPath> hidden, Listener listener, DocumentReader documents) {
        VirtualFileSystem copy = new VirtualFileSystem(workspace, limits, writeScope, hidden, listener, lock, documents);
        copy.mounts.putAll(mounts);
        return copy;
    }

    /**
     * The same files, and {@link #readText} reads the documents the reader takes (a PDF) as their text: {@code read_file},
     * {@code grep_files} and the other functions that read text read them too. They are still not written as text:
     * nothing is appended to one ({@link #writeText}).
     */
    public VirtualFileSystem withDocuments(DocumentReader reader) {
        return copyWith(writeScope, hidden, listener, reader);
    }

    /** Whether the file is read as text by the reader of documents ({@link #withDocuments}). */
    public boolean isDocument(VirtualPath file) {
        return documents != null && !isHidden(file) && documents.reads(file);
    }

    /**
     * The same files with one change: only the folder (and what is below it) can be changed, everything else reads as before and is
     * read only. For a sub-agent, which writes in a folder of its own.
     */
    public VirtualFileSystem scopedTo(VirtualPath folder) {
        return copyWith(folder, hidden, listener);
    }

    /**
     * The same files without the paths the predicate names, and what is below them: for this view they are not there. They
     * are not listed or walked, {@link #stat} gives null and reading them fails as for a missing file; a file can't be
     * written, created or unpacked over them, and a folder that has something hidden in it is not deleted, moved or copied
     * whole (its other files are, one by one). The whole workspace can't be cleared, replaced or archived through the view.
     * Hiding more than once hides what each predicate names.
     *
     * @param hide whether the path itself is hidden; asked for the path and each folder above it
     */
    public VirtualFileSystem hiding(Predicate<VirtualPath> hide) {
        return copyWith(writeScope, hidden == null ? hide : hidden.or(hide), listener);
    }

    /**
     * The same files, and the listener is told of every change made through this view (and through the views made from it).
     * Listening more than once tells each listener, the first one first.
     */
    public VirtualFileSystem listening(Listener next) {
        return copyWith(writeScope, hidden, listener == null ? next : chain(listener, next));
    }

    private static Listener chain(Listener first, Listener second) {
        return new Listener() {
            @Override
            public void written(VirtualPath file) {
                first.written(file);
                second.written(file);
            }

            @Override
            public void created(VirtualPath folder) {
                first.created(folder);
                second.created(folder);
            }

            @Override
            public void moved(VirtualPath from, VirtualPath to) {
                first.moved(from, to);
                second.moved(from, to);
            }

            @Override
            public void copied(VirtualPath from, VirtualPath to) {
                first.copied(from, to);
                second.copied(from, to);
            }

            @Override
            public void deleted(VirtualPath path) {
                first.deleted(path);
                second.deleted(path);
            }

            @Override
            public void cleared() {
                first.cleared();
                second.cleared();
            }
        };
    }

    /**
     * Whether this view hides the path: the predicates of {@link #hiding} name it or a folder above it.
     */
    public boolean isHidden(VirtualPath path) {
        if (hidden == null) {
            return false;
        }
        for (VirtualPath at = path; at != null && !at.isRoot(); at = at.getParent()) {
            if (hidden.test(at)) {
                return true;
            }
        }
        return false;
    }

    /** Whether the folder has something hidden below it (the folder itself not counted). */
    private boolean hidesInside(VirtualPath path) {
        if (hidden == null) {
            return false;
        }
        VirtualEntry entry = mountFor(path).stat(path);
        if (entry == null || !entry.directory()) {
            return false;
        }
        List<VirtualEntry> found = new ArrayList<>();
        walk(mountFor(path), path, Integer.MAX_VALUE, found, false);
        return found.stream().anyMatch(inside -> isHidden(inside.path()));
    }

    /** Refuses a path this view hides: as missing when it is to be read or deleted, as not usable when it is to be written. */
    private void refuseHidden(VirtualPath path, boolean write) {
        if (isHidden(path)) {
            throw new VirtualFileException(write ? path + " can't be used, choose another name" : "There is nothing at " + path);
        }
    }

    private void refuseHiddenInside(VirtualPath folder, String what) {
        if (hidesInside(folder)) {
            throw new VirtualFileException("The folder " + folder + " can't be " + what + " whole; do it with its files one by one");
        }
    }

    private void refuseWhenHiding() {
        if (hidden != null) {
            throw new VirtualFileException("The whole workspace can't be changed from here");
        }
    }

    /**
     * Runs the change and tells the listener, both under the lock of the workspace. What the change depends on (that a
     * path is not hidden) is asked again inside it: only under the lock does the answer hold until the change is made.
     */
    private <T> T change(java.util.function.Supplier<T> action, java.util.function.Consumer<Listener> tell) {
        lock.lock();
        try {
            T result = action.get();
            if (listener != null) {
                tell.accept(listener);
            }
            return result;
        } finally {
            lock.unlock();
        }
    }

    private void change(Runnable action, java.util.function.Consumer<Listener> tell) {
        change(() -> {
            action.run();
            return null;
        }, tell);
    }

    /**
     * The folder this file system can change, null when it can change the whole workspace.
     */
    public VirtualPath getWriteScope() {
        return writeScope;
    }

    /**
     * A workspace alone, with no name reserved at its root.
     *
     * @param folder the workspace, created when missing
     * @param lock   shared by everything that changes this workspace; reentrant (a {@code ReentrantLock}): a change
     *               takes it here and again in the mount
     */
    public static VirtualFileSystem ofWorkspace(Path folder, WorkspaceLimits limits, Lock lock) {
        return ofWorkspace(folder, limits, lock, Set.of());
    }

    /**
     * A workspace whose root can't have files or folders of the given names (in any case): the names of the mounts
     * that are put next to it ({@link #mount}), whether or not they are there this time, so a look at the workspace
     * alone does not let the user create a name a run would hide.
     *
     * @param folder   the workspace, created when missing
     * @param lock     shared by everything that changes this workspace; reentrant (a {@code ReentrantLock}): a change
     *                 takes it here and again in the mount
     * @param reserved names that can't be created at the root of the workspace
     */
    public static VirtualFileSystem ofWorkspace(Path folder, WorkspaceLimits limits, Lock lock, Set<String> reserved) {
        return new VirtualFileSystem(new WorkspaceMount(folder, limits, lock, reserved), limits, lock);
    }

    /**
     * Puts another mount at the root, next to the workspace; a file or folder of the workspace with its name is hidden
     * by it, so reserve the name ({@link #ofWorkspace(Path, WorkspaceLimits, Lock, Set)}).
     *
     * @param name  the name of the mount at the root, for example {@code checkpoints}
     * @param mount the mount, which answers for paths that start with {@code /name}
     * @return this
     * @throws VirtualFileException when the name is not a valid name
     */
    public VirtualFileSystem mount(String name, VirtualMount mount) {
        mounts.put(VirtualPath.ROOT.resolve(name), mount);
        return this;
    }

    /** The limits of the workspace (size of a file, of all files, number of files). */
    public WorkspaceLimits getLimits() {
        return limits;
    }

    /**
     * @throws VirtualFileException when the text is not a valid path
     */
    public VirtualPath parse(String text) {
        return VirtualPath.parse(text);
    }

    private VirtualMount mountFor(VirtualPath path) {
        for (Map.Entry<VirtualPath, VirtualMount> mount : mounts.entrySet()) {
            if (path.startsWith(mount.getKey())) {
                return mount.getValue();
            }
        }
        return workspace;
    }

    private VirtualMount writableMountFor(VirtualPath path) {
        VirtualMount mount = mountFor(path);
        if (!mount.isWritable()) {
            throw new VirtualFileException(path + " is read only");
        }
        if (writeScope != null && !path.startsWith(writeScope)) {
            throw new VirtualFileException(path + " is read only for you, you can change only " + writeScope + " and what is in it");
        }
        return mount;
    }

    /**
     * Whether the file can be written: not in a read only mount, inside the write scope, and not hidden.
     *
     * @throws VirtualFileException when it can't, the message says why
     */
    public void checkWritable(VirtualPath file) {
        refuseHidden(file, true);
        writableMountFor(file);
    }

    /**
     * @return the file or folder, null when there is none
     */
    public VirtualEntry stat(VirtualPath path) {
        if (path.isRoot()) {
            return new VirtualEntry(path, true, 0, null);
        }
        if (isHidden(path)) {
            return null;
        }
        return mountFor(path).stat(path);
    }

    /**
     * The entries of a folder, folders first then by name; the root lists the other mounts as well.
     */
    public List<VirtualEntry> list(VirtualPath folder) {
        if (isHidden(folder)) {
            throw new VirtualFileException("There is no folder " + folder);
        }
        List<VirtualEntry> entries = new ArrayList<>(mountFor(folder).list(folder));
        entries.removeIf(entry -> isHidden(entry.path()));
        if (folder.isRoot()) {
            // a file of the workspace the name of a mount is hidden by it
            entries.removeIf(entry -> mounts.keySet().stream().anyMatch(point -> point.getName().equalsIgnoreCase(entry.path().getName())));
            // the folders of the other mounts come first, their files by name among the files
            List<VirtualEntry> mountEntries = mountEntries();
            entries.addAll(0, mountEntries.stream().filter(VirtualEntry::directory).toList());
            for (VirtualEntry file : mountEntries.stream().filter(e -> !e.directory()).toList()) {
                String name = file.path().getName().toLowerCase(Locale.ROOT);
                int at = 0;
                while (at < entries.size() && (entries.get(at).directory()
                        || entries.get(at).path().getName().toLowerCase(Locale.ROOT).compareTo(name) < 0)) {
                    at++;
                }
                entries.add(at, file);
            }
        }
        return entries;
    }

    /**
     * The other mounts as they appear at the root, a folder or a file each.
     */
    public List<VirtualEntry> mountEntries() {
        List<VirtualEntry> entries = new ArrayList<>();
        mounts.forEach((point, mount) -> {
            if (!isHidden(point)) {
                entries.add(mount.stat(point));
            }
        });
        return entries;
    }

    /**
     * Everything below a folder, folders before what is in them, at most {@code limit} entries; ask for one more than
     * needed to know whether there is more. Other mounts are not entered from the root.
     */
    public List<VirtualEntry> walk(VirtualPath folder, int limit) {
        if (isHidden(folder)) {
            throw new VirtualFileException("There is no folder " + folder);
        }
        List<VirtualEntry> found = new ArrayList<>();
        walk(mountFor(folder), folder, limit, found, true);
        return found;
    }

    private void walk(VirtualMount mount, VirtualPath folder, int limit, List<VirtualEntry> found, boolean hide) {
        for (VirtualEntry entry : mount.list(folder)) {
            if (found.size() >= limit) {
                return;
            }
            if (hide && isHidden(entry.path())) {
                continue;
            }
            found.add(entry);
            if (entry.directory()) {
                walk(mount, entry.path(), limit, found, hide);
            }
        }
    }

    /**
     * The bytes of a file: a text file of at most {@link WorkspaceLimits#maxFileBytes()}, an image of at most
     * {@link WorkspaceLimits#maxImageBytes()}, a zip file of at most {@link WorkspaceLimits#maxArchiveBytes()}.
     */
    public byte[] read(VirtualPath file) {
        if (isHidden(file)) {
            throw new VirtualFileException("There is no file " + file);
        }
        byte[] bytes = mountFor(file).read(file);
        if (bytes.length > limits.maxFileBytes() && !ImageFiles.isImage(bytes) && !ArchiveFiles.isZip(bytes)) {
            throw new VirtualFileException("The file " + file + " is larger than the limit of " + limits.maxFileBytes() + " bytes");
        }
        return bytes;
    }

    /**
     * The file as text.
     *
     * @throws VirtualFileException when it is not UTF-8 text (an image says so)
     */
    public String readText(VirtualPath file) {
        if (isDocument(file)) {
            VirtualEntry entry = stat(file);
            if (entry == null || entry.directory()) {
                throw new VirtualFileException(entry == null ? "There is no file " + file : file + " is a folder, not a file");
            }
            return documents.text(this, file);
        }
        byte[] bytes = read(file);
        if (ImageFiles.isImage(bytes)) {
            throw new VirtualFileException(file + " is an image, not a text file; view_image shows it to you");
        }
        if (ArchiveFiles.isZip(bytes)) {
            throw new VirtualFileException(file + " is a zip file, not a text file; unzip_file unpacks it into a folder");
        }
        return decodeText(bytes, file);
    }

    /**
     * The image file, as what a model is sent of it ({@link ImageFiles#prepare}).
     *
     * @throws VirtualFileException when there is no such file or it is not an image
     */
    public ImageFiles.Prepared readImage(VirtualPath file) {
        return ImageFiles.prepare(read(file), file);
    }

    /**
     * Whether the path is a file that holds an image.
     */
    public boolean isImage(VirtualPath file) {
        VirtualEntry entry = stat(file);
        if (entry == null || entry.directory()) {
            return false;
        }
        try {
            return ImageFiles.isImage(read(file));
        } catch (VirtualFileException e) {
            return false;
        }
    }

    /**
     * The bytes as text, what the model can read and write: UTF-8 with no NUL character.
     *
     * @param file the name for the message
     * @throws VirtualFileException when it is not text
     */
    public static String decodeText(byte[] bytes, VirtualPath file) {
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            if (text.indexOf('\0') >= 0) {
                throw new CharacterCodingException();
            }
            return text;
        } catch (CharacterCodingException e) {
            throw new VirtualFileException(file + " is not a text file");
        }
    }

    /**
     * Creates or replaces a file (or appends to it) with the text, in UTF-8.
     *
     * @throws VirtualFileException when the text is to be appended to a document ({@link #isDocument}): its content is
     *                              not the text that is read of it
     */
    public void writeText(VirtualPath file, String text, boolean append) {
        if (text.indexOf('\0') >= 0) {
            throw new VirtualFileException("Only text can be written, the content has a NUL character");
        }
        refuseHidden(file, true);
        if (append && isDocument(file)) {
            throw new VirtualFileException(file + " is a document you read as text; it can't be changed. Write what you need into a text file");
        }
        VirtualMount mount = writableMountFor(file);
        change(() -> {
            refuseHidden(file, true);
            mount.write(file, text.getBytes(StandardCharsets.UTF_8), append);
        }, l -> l.written(file));
    }

    /**
     * Creates a text file like {@link #writeText}, but only where nothing is yet: that nothing is there is asked under the
     * lock of the workspace, so a file someone else made meanwhile is not replaced.
     *
     * @throws VirtualFileException when a file or folder of that name exists, or the file can't be written
     */
    public void createText(VirtualPath file, String text) {
        lock.lock();
        try {
            if (stat(file) != null) {
                throw new VirtualFileException(file + " exists already; choose another name");
            }
            writeText(file, text, false);
        } finally {
            lock.unlock();
        }
    }

    /**
     * The content of a file as a stream, whatever its size and kind: for reading a large file (a PDF to convert) without
     * holding it in memory. The caller closes it.
     *
     * @throws VirtualFileException when there is no such file
     */
    public java.io.InputStream open(VirtualPath file) {
        refuseHidden(file, false);
        return mountFor(file).open(file);
    }

    /**
     * Creates a file or replaces it with a copy of a file of the disk, its bytes as they are, whatever they are (a PDF, a
     * download), streamed: it is never held in memory. It counts against the total and the number of files like any file.
     *
     * @param maxBytes the largest the file may be (the caller's limit for such files)
     * @throws VirtualFileException when it is too large, the workspace is full, or the path can't be written
     */
    public void writeFile(VirtualPath file, java.nio.file.Path source, long maxBytes) {
        refuseHidden(file, true);
        VirtualMount mount = writableMountFor(file);
        change(() -> {
            refuseHidden(file, true);
            mount.copyIn(file, source, maxBytes);
        }, l -> l.written(file));
    }

    /**
     * Creates an image file or replaces it, the bytes as they are. It counts against the total and the number of files
     * like any file, the size it may have is {@link WorkspaceLimits#maxImageBytes()}.
     *
     * @throws VirtualFileException when the bytes are not a PNG, a JPEG, a GIF or a WebP, or have too many pixels
     */
    public void writeImage(VirtualPath file, byte[] content) {
        ImageFiles.check(content, file);
        refuseHidden(file, true);
        VirtualMount mount = writableMountFor(file);
        change(() -> {
            refuseHidden(file, true);
            mount.writeImage(file, content);
        }, l -> l.written(file));
    }

    /**
     * Creates a zip file or replaces it, the bytes as they are. It counts against the total and the number of files
     * like any file, the size it may have is {@link WorkspaceLimits#maxArchiveBytes()}.
     *
     * @throws VirtualFileException when the bytes don't start like a zip file
     */
    public void writeArchive(VirtualPath file, byte[] content) {
        if (!ArchiveFiles.isZip(content)) {
            throw new VirtualFileException(file + " is not a zip file");
        }
        refuseHidden(file, true);
        VirtualMount mount = writableMountFor(file);
        change(() -> {
            refuseHidden(file, true);
            mount.writeArchive(file, content);
        }, l -> l.written(file));
    }

    /**
     * Unpacks a zip file of the workspace into a folder that does not exist yet. All or nothing, and the archive is
     * not trusted: see {@link ZipExtractor} for what is checked, the limits of the workspace hold for what is unpacked.
     *
     * @return what was unpacked and what was left out
     * @throws VirtualFileException when the file is not a zip file, the archive is refused, the target exists, or the
     *                              paths are not on the same mount that can be changed
     */
    public UnzipResult unzip(VirtualPath archive, VirtualPath target) {
        refuseHidden(archive, false);
        refuseHidden(target, true);
        VirtualMount source = mountFor(archive);
        VirtualMount destination = writableMountFor(target);
        if (source != destination) {
            throw new VirtualFileException("A zip file can't be unpacked between " + archive + " and " + target);
        }
        return change(() -> {
            refuseHidden(archive, false);
            refuseHidden(target, true);
            return destination.unzip(archive, target);
        }, l -> l.created(target));
    }

    /**
     * Creates an empty folder (and the folders above it); folders don't count against the limits.
     *
     * @throws VirtualFileException when the name is taken or not allowed, or the path is on a mount that can't be changed
     */
    public void createFolder(VirtualPath folder) {
        refuseHidden(folder, true);
        VirtualMount mount = writableMountFor(folder);
        change(() -> {
            refuseHidden(folder, true);
            mount.createFolder(folder);
        }, l -> l.created(folder));
    }

    /** Deletes the file or the folder; a folder that is not empty only when {@code recursive}. */
    public void delete(VirtualPath path, boolean recursive) {
        refuseHidden(path, false);
        VirtualMount mount = writableMountFor(path);
        change(() -> {
            refuseHidden(path, false);
            refuseHiddenInside(path, "deleted");
            mount.delete(path, recursive);
        }, l -> l.deleted(path));
    }

    /**
     * Moves or renames a file or a folder to a name that is not taken.
     *
     * @throws VirtualFileException when the source is missing, the target exists, a folder would go into itself, or a
     *                              path is on a mount that can't be changed (the two must be on the same mount)
     */
    public void move(VirtualPath from, VirtualPath to) {
        refuseHidden(from, false);
        refuseHidden(to, true);
        VirtualMount source = writableMountFor(from);
        if (writableMountFor(to) != source) {
            throw new VirtualFileException("A file can't be moved between " + from + " and " + to);
        }
        change(() -> {
            refuseHidden(from, false);
            refuseHidden(to, true);
            refuseHiddenInside(from, "moved");
            source.move(from, to);
        }, l -> l.moved(from, to));
    }

    /**
     * Copies a file or a folder to a name that is not taken.
     *
     * @return the files and bytes copied
     * @throws VirtualFileException when the source is missing, the target exists, a folder would go into itself, the
     *                              copy does not fit the limits, or the paths are not on the same mount that can be changed
     */
    public WorkspaceUsage copy(VirtualPath from, VirtualPath to) {
        refuseHidden(from, false);
        refuseHidden(to, true);
        VirtualMount source = mountFor(from);
        VirtualMount target = writableMountFor(to);
        if (source != target) {
            throw new VirtualFileException("A file can't be copied between " + from + " and " + to);
        }
        return change(() -> {
            refuseHidden(from, false);
            refuseHidden(to, true);
            refuseHiddenInside(from, "copied");
            return target.copy(from, to);
        }, l -> l.copied(from, to));
    }

    /**
     * The virtual path of a real one, what every output to the model goes through.
     *
     * @throws VirtualFileException when no mount holds the path, which is also how a stray real path is kept from
     *                              leaving
     */
    public VirtualPath toVirtual(Path real) {
        for (VirtualMount mount : mounts.values()) {
            VirtualPath path = mount.toVirtual(real);
            if (path != null) {
                return path;
            }
        }
        VirtualPath path = workspace.toVirtual(real);
        if (path == null) {
            throw new VirtualFileException("The path is not in the workspace");
        }
        return path;
    }

    /**
     * What the workspace holds.
     */
    public WorkspaceUsage getUsage() {
        return workspace.usage();
    }

    /**
     * Deletes everything in the workspace.
     */
    public void clearWorkspace() {
        refuseWhenScoped();
        refuseWhenHiding();
        change(workspace::clear, Listener::cleared);
    }

    /**
     * Deletes the files and all the folders of the workspace except what is kept: a file or folder named by its path, or
     * the ones a pattern ({@link VirtualGlob}) matches. A kept folder keeps what is in it, a kept file keeps the folders
     * above it. Nothing is deleted when something to keep is not there.
     *
     * @param keep paths or patterns, may be empty
     * @throws VirtualFileException when something to keep is not in the workspace
     */
    public Cleared clearWorkspace(List<String> keep) {
        refuseWhenScoped();
        refuseWhenHiding();
        List<VirtualPath> kept = new ArrayList<>();
        List<VirtualEntry> everything = null;
        for (String item : keep) {
            if (StringUtils.containsAny(item, '*', '?', '[', '{')) {
                VirtualGlob glob = VirtualGlob.parse(item);
                if (everything == null) {
                    everything = walk(VirtualPath.ROOT, Integer.MAX_VALUE);
                }
                List<VirtualPath> matched = everything.stream().map(VirtualEntry::path)
                        .filter(path -> glob.matches(VirtualPath.ROOT, path)).toList();
                if (matched.isEmpty()) {
                    throw new VirtualFileException("Nothing in the workspace matches " + VirtualPath.printable(item));
                }
                kept.addAll(matched);
                continue;
            }
            VirtualPath path = parse(item);
            if (path.isRoot()) {
                throw new VirtualFileException("The workspace itself can't be kept, name what to keep in it");
            }
            if (mountFor(path) != workspace) {
                throw new VirtualFileException(path + " is not in the workspace");
            }
            if (stat(path) == null) {
                throw new VirtualFileException("There is nothing at " + path + " to keep");
            }
            kept.add(path);
        }
        int[] counts = new int[2];
        // the listener is told of each file or folder deleted, under the lock
        lock.lock();
        try {
            clear(VirtualPath.ROOT, kept, counts);
        } finally {
            lock.unlock();
        }
        return new Cleared(counts[0], counts[1], List.copyOf(kept));
    }

    private void clear(VirtualPath folder, List<VirtualPath> kept, int[] counts) {
        for (VirtualEntry entry : workspace.list(folder)) {
            VirtualPath path = entry.path();
            if (kept.stream().anyMatch(path::startsWith)) {
                continue;
            }
            if (entry.directory() && kept.stream().anyMatch(keep -> keep.startsWith(path))) {
                clear(path, kept, counts);
                continue;
            }
            if (entry.directory()) {
                for (VirtualEntry inside : walk(path, Integer.MAX_VALUE)) {
                    counts[inside.directory() ? 1 : 0]++;
                }
                counts[1]++;
            } else {
                counts[0]++;
            }
            workspace.delete(path, true);
            if (listener != null) {
                listener.deleted(path);
            }
        }
    }

    /**
     * What {@link #clearWorkspace(List)} deleted and what it left.
     *
     * @param kept the files and folders that were named to be kept, as paths
     */
    public record Cleared(int files, int folders, List<VirtualPath> kept) {
    }

    /**
     * Writes the workspace into the archive as entries below {@code prefix} (ending with a slash), for a checkpoint.
     */
    public WorkspaceUsage snapshotWorkspace(java.util.zip.ZipOutputStream zip, String prefix) {
        refuseWhenHiding();
        return workspace.snapshotTo(zip, prefix);
    }

    /**
     * Replaces everything in the workspace with what the archive holds below {@code prefix}; a failure changes nothing.
     *
     * @param maxBytes the most the files may take unpacked
     * @return the files that were in the workspace and are gone, as paths
     */
    public List<String> restoreWorkspace(java.util.zip.ZipFile zip, String prefix, long maxBytes) {
        refuseWhenScoped();
        refuseWhenHiding();
        return change(() -> workspace.replaceFrom(zip, prefix, maxBytes), Listener::cleared);
    }

    /**
     * Copies the workspace of another file system into this one.
     */
    public void copyWorkspaceFrom(VirtualFileSystem other) {
        refuseWhenScoped();
        refuseWhenHiding();
        other.refuseWhenHiding();
        change(() -> workspace.copyFrom(other.workspace), Listener::cleared);
    }

    private void refuseWhenScoped() {
        if (writeScope != null) {
            throw new VirtualFileException("The workspace can't be replaced from " + writeScope);
        }
    }

}
