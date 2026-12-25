package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.domain.service.agent.VirtualEntry;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileSystem;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;
import com.github.enerccio.llm.commons.domain.service.agent.WorkspaceLimits;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.TestImages;
import com.github.enerccio.llm.commons.ui.dialogs.NewTextFileDialog;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.data.provider.Query;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The files of a workspace as the user sees them: folders to enter, text to read, files to delete, uploads. The
 * workspace is a folder of the test over {@link WorkspaceBrowser.Source#of}, with small limits; an application's agent
 * workspace behind it is tested by {@code AgentWorkspaceSourceTest}.
 */
class WorkspaceBrowserTest extends PlatformTestBase {

    private static final WorkspaceLimits LIMITS = new WorkspaceLimits(10_000, 100_000, 20);

    @TempDir
    Path home;

    // UI.setCurrent keeps only a weak reference, see GpuLockSelectTest
    private UI ui;
    private VirtualFileSystem files;
    private final AtomicBoolean busy = new AtomicBoolean();

    @BeforeEach
    void setUp() throws Exception {
        ui = new UI();
        UI.setCurrent(ui);
        login();
        files = VirtualFileSystem.ofWorkspace(home.resolve("workspace"), LIMITS, new ReentrantLock());
    }

    @AfterEach
    void noCurrentUI() {
        UI.setCurrent(null);
        ui = null;
    }

    private WorkspaceBrowser browser() {
        WorkspaceBrowser browser = new WorkspaceBrowser(WorkspaceBrowser.Source.of(files), busy::get);
        browser.create();
        return browser;
    }

    @Test
    void aPhoneShowsTheSizeUnderTheNameAndTheToolbarAsIcons() {
        write("/notes.txt", "hello");
        WorkspaceBrowser browser = new WorkspaceBrowser(WorkspaceBrowser.Source.of(files), busy::get);
        browser.setPhone(true);
        browser.create();

        assertThat(browser.getGrid().getColumns()).as("name and buttons, the size is under the name").hasSize(2);
        assertThat(com.github.enerccio.llm.commons.test.ComponentTree.all(browser.nameCell(entry(browser, "notes.txt")),
                com.vaadin.flow.component.html.Span.class).map(s -> s.getElement().getText()).toList()).contains("notes.txt", "5 bytes");
        assertThat(com.github.enerccio.llm.commons.test.ComponentTree.all(browser, com.vaadin.flow.component.button.Button.class)
                .filter(b -> b.getAriaLabel().filter("Up"::equals).isPresent()).findFirst().orElseThrow().getText()).isEmpty();
    }

    private void write(String path, String text) {
        files.writeText(VirtualPath.parse(path), text, false);
    }

    private static List<String> names(WorkspaceBrowser browser) {
        return browser.getGrid().getDataProvider().fetch(new Query<>()).map(e -> e.path().getName()).toList();
    }

    private static VirtualEntry entry(WorkspaceBrowser browser, String name) {
        return browser.getGrid().getDataProvider().fetch(new Query<>()).filter(e -> e.path().getName().equals(name))
                .findFirst().orElseThrow();
    }

    @Test
    void theSourceAddsItsOwnButtonsToARow() {
        write("/notes.txt", "hello");
        write("/reports/a.md", "a");
        WorkspaceBrowser.Source plain = WorkspaceBrowser.Source.of(files);
        WorkspaceBrowser browser = new WorkspaceBrowser(new WorkspaceBrowser.Source() {
            @Override
            public VirtualFileSystem open() throws Exception {
                return plain.open();
            }

            @Override
            public void clear() throws Exception {
                plain.clear();
            }

            @Override
            public WorkspaceLimits limits() {
                return plain.limits();
            }

            @Override
            public List<com.vaadin.flow.component.Component> actions(VirtualEntry entry, Runnable refresh) {
                return List.of(new com.vaadin.flow.component.button.Button("mark " + entry.path().getName()));
            }
        }, busy::get);
        browser.create();

        for (String name : List.of("notes.txt", "reports")) {
            assertThat(com.github.enerccio.llm.commons.test.ComponentTree.all(browser.actions(entry(browser, name)),
                    com.vaadin.flow.component.button.Button.class).map(com.vaadin.flow.component.button.Button::getText).toList())
                    .as("its button first, then download (a file) and delete").startsWith("mark " + name)
                    .hasSize(name.equals("reports") ? 2 : 3);
        }
    }

    @Test
    void anEmptyWorkspaceSaysSo() {
        WorkspaceBrowser browser = browser();

        assertThat(names(browser)).isEmpty();
        assertThat(browser.getUsageLabel().getText()).isEqualTo("The workspace is empty.");
        assertThat(browser.getUpButton().isEnabled()).isFalse();
    }

    @Test
    void listsFoldersFirstAndShowsTheUsage() {
        write("/notes.md", "my notes");
        write("/reports/continuity.md", "all fine");
        write("/a.txt", "a");

        WorkspaceBrowser browser = browser();

        assertThat(names(browser)).containsExactly("reports", "a.txt", "notes.md");
        assertThat(browser.getUsageLabel().getText()).startsWith("3 files");
    }

    @Test
    void aTextFileIsShown() {
        write("/notes.md", "my notes\nsecond line");
        WorkspaceBrowser browser = browser();

        browser.open(entry(browser, "notes.md"));

        assertThat(browser.getViewer().getValue()).isEqualTo("my notes\nsecond line");
    }

    @Test
    void aLongFileIsCut() {
        write("/long.txt", "x".repeat(WorkspaceBrowser.VIEW_LIMIT + 500));
        WorkspaceBrowser browser = browser();

        browser.open(entry(browser, "long.txt"));

        assertThat(browser.getViewer().getValue()).hasSize(WorkspaceBrowser.VIEW_LIMIT);
    }

    @Test
    void foldersAreEnteredAndLeft() {
        write("/reports/continuity.md", "all fine");
        WorkspaceBrowser browser = browser();

        browser.open(entry(browser, "reports"));

        assertThat(browser.getFolder().getName()).isEqualTo("reports");
        assertThat(names(browser)).containsExactly("continuity.md");
        assertThat(browser.getUpButton().isEnabled()).isTrue();

        browser.getUpButton().click();

        assertThat(browser.getFolder().isRoot()).isTrue();
        assertThat(names(browser)).containsExactly("reports");
    }

    @Test
    void aFileCanBeDeleted() {
        write("/a.txt", "a");
        write("/b.txt", "b");
        WorkspaceBrowser browser = browser();

        browser.delete(entry(browser, "a.txt"));

        assertThat(names(browser)).containsExactly("b.txt");
        assertThat(files.stat(VirtualPath.parse("/a.txt"))).isNull();
    }

    @Test
    void clearingDeletesEverything() throws Exception {
        write("/a.txt", "a");
        write("/reports/b.txt", "b");
        WorkspaceBrowser browser = browser();

        browser.clear();

        assertThat(names(browser)).isEmpty();
        assertThat(files.list(VirtualPath.ROOT)).isEmpty();
    }

    @Test
    void aFolderIsCreatedInTheOpenFolder() {
        write("/reports/continuity.md", "all fine");
        WorkspaceBrowser browser = browser();
        browser.createFolder("drafts");
        browser.open(entry(browser, "reports"));

        browser.createFolder(" chapters ");

        assertThat(names(browser)).containsExactly("chapters", "continuity.md");
        assertThat(files.stat(VirtualPath.parse("/reports/chapters")).directory()).isTrue();
        assertThat(files.stat(VirtualPath.parse("/drafts")).directory()).isTrue();
    }

    @Test
    void aFolderWithABadNameOrOneThatExistsIsRefused() {
        write("/notes.md", "my notes");
        WorkspaceBrowser browser = browser();

        browser.createFolder("a/b:c");
        browser.createFolder("notes.md");

        assertThat(names(browser)).containsExactly("notes.md");
    }

    @Test
    void aTextFileIsWrittenInTheDialogIntoTheOpenFolder() {
        write("/reports/continuity.md", "all fine");
        WorkspaceBrowser browser = browser();
        browser.open(entry(browser, "reports"));
        browser.getNewFileButton().click();
        NewTextFileDialog dialog = browser.newTextFile();

        save(dialog, " plot.md ", "žluťoučký\nkůň");

        assertThat(dialog.isOpened()).isFalse();
        assertThat(names(browser)).containsExactly("continuity.md", "plot.md");
        assertThat(files.readText(VirtualPath.parse("/reports/plot.md"))).isEqualTo("žluťoučký\nkůň");
    }

    @Test
    void theNameOfANewFileMayHaveFoldersAndTheContentMayBeEmpty() {
        WorkspaceBrowser browser = browser();

        save(browser.newTextFile(), "notes/people/anna.md", "");

        assertThat(browser.getFolder()).as("the list shows the new file").isEqualTo(VirtualPath.parse("/notes/people"));
        assertThat(names(browser)).containsExactly("anna.md");
        assertThat(files.readText(VirtualPath.parse("/notes/people/anna.md"))).isEmpty();
    }

    @Test
    void aNewFileReplacesNothingAndTheDialogKeepsWhatWasTyped() {
        write("/notes.md", "my notes");
        write("/reports/a.md", "a");
        WorkspaceBrowser browser = browser();
        NewTextFileDialog dialog = browser.newTextFile();

        for (String taken : List.of("notes.md", "NOTES.md", "reports")) {
            save(dialog, taken, "replaced");

            assertThat(dialog.isOpened()).isTrue();
            assertThat(dialog.getProblem()).as(taken).isEqualTo(taken.equals("NOTES.md")
                    ? "There is already \"notes.md\" here; names that differ only in case are the same name"
                    : "/" + taken + " already exists. Choose another name.");
            assertThat(dialog.getNameField().getValue()).isEqualTo(taken);
            assertThat(dialog.getContentField().getValue()).isEqualTo("replaced");
        }
        assertThat(files.readText(VirtualPath.parse("/notes.md"))).isEqualTo("my notes");

        save(dialog, "other.md", "kept");

        assertThat(dialog.isOpened()).isFalse();
        assertThat(files.readText(VirtualPath.parse("/other.md"))).isEqualTo("kept");
    }

    @Test
    void aNewFileNeedsAGoodNameBelowTheOpenFolder() {
        write("/reports/a.md", "a");
        WorkspaceBrowser browser = browser();
        browser.open(entry(browser, "reports"));
        NewTextFileDialog dialog = browser.newTextFile();

        for (String bad : List.of("../plot.md", "../../plot.md", "x/../../plot.md", "/plot.md", "x//plot.md", "x/", "./plot.md",
                "a:b.md", "a\\b.md", "plot.", "CON", "x".repeat(150), "a.md/b.md", "d/".repeat(VirtualPath.MAX_DEPTH) + "a.md")) {
            save(dialog, bad, "text");

            assertThat(dialog.isOpened()).as(bad).isTrue();
            assertThat(dialog.getProblem()).as(bad).isNotEmpty();
            if (bad.contains("..")) {
                assertThat(dialog.getProblem()).isEqualTo("\"..\" is not allowed in the name, the file goes into /reports");
            }
        }
        save(dialog, "  ", "text");
        assertThat(dialog.isOpened()).isTrue();
        assertThat(dialog.getNameField().isInvalid()).isTrue();
        assertThat(files.getUsage().files()).isEqualTo(1);
        assertThat(files.list(VirtualPath.ROOT)).hasSize(1);
    }

    @Test
    void aNewFileIsNotWrittenOverAHiddenPath() {
        write("/secret/plan.md", "the plan");
        VirtualFileSystem view = files.hiding(path -> path.equals(VirtualPath.parse("/secret")));
        WorkspaceBrowser browser = new WorkspaceBrowser(WorkspaceBrowser.Source.of(view), busy::get);
        browser.create();
        NewTextFileDialog dialog = browser.newTextFile();

        for (String hidden : List.of("secret", "secret/plan.md", "secret/other.md")) {
            save(dialog, hidden, "mine");

            assertThat(dialog.isOpened()).isTrue();
            assertThat(dialog.getProblem()).isEqualTo("/" + hidden + " can't be used, choose another name");
        }
        assertThat(files.readText(VirtualPath.parse("/secret/plan.md"))).isEqualTo("the plan");
        assertThat(files.getUsage().files()).isEqualTo(1);
    }

    @Test
    void aNewFileKeepsTheLimits() {
        WorkspaceBrowser browser = browser();
        NewTextFileDialog dialog = browser.newTextFile();

        save(dialog, "big.txt", "x".repeat((int) LIMITS.maxFileBytes() + 1));
        assertThat(dialog.isOpened()).isTrue();
        assertThat(dialog.getProblem()).contains("the limit of a file is " + LIMITS.maxFileBytes());

        for (int i = 0; i < LIMITS.maxFiles(); i++) {
            write("/f" + i + ".txt", "x");
        }
        save(dialog, "one-more.txt", "x");
        assertThat(dialog.isOpened()).isTrue();
        assertThat(dialog.getProblem()).contains("the most files it can have");
        assertThat(files.getUsage().files()).isEqualTo(LIMITS.maxFiles());
    }

    @Test
    void aNewFileIsNotSavedOnceSomethingWorksOnTheFiles() {
        WorkspaceBrowser browser = browser();
        NewTextFileDialog dialog = browser.newTextFile();
        busy.set(true);

        save(dialog, "a.txt", "a");

        assertThat(dialog.isOpened()).isTrue();
        assertThat(dialog.getProblem()).isEqualTo("The agent is working. Pause it to change its files.");
        assertThat(files.getUsage().files()).isZero();
        busy.set(false);
        dialog.getSaveButton().click();
        assertThat(dialog.isOpened()).isFalse();
        assertThat(names(browser)).containsExactly("a.txt");
    }

    private static void save(NewTextFileDialog dialog, String name, String content) {
        dialog.getNameField().setValue(name);
        dialog.getContentField().setValue(content);
        dialog.getSaveButton().click();
    }

    @Test
    void anUploadedTextFileLandsInTheOpenFolder() {
        write("/reports/continuity.md", "all fine");
        WorkspaceBrowser browser = browser();
        browser.open(entry(browser, "reports"));

        browser.upload("plot.md", "žluťoučký kůň".getBytes(StandardCharsets.UTF_8));

        assertThat(names(browser)).containsExactly("continuity.md", "plot.md");
        assertThat(files.readText(VirtualPath.parse("/reports/plot.md"))).isEqualTo("žluťoučký kůň");
    }

    @Test
    void anUploadHasToBeTextWithAGoodNameAndNothingThatExists() {
        write("/notes.md", "my notes");
        WorkspaceBrowser browser = browser();

        browser.upload("image.png", new byte[]{(byte) 0x89, 'P', 'N', 'G', 0, 1});
        browser.upload("a:b.md", "x".getBytes(StandardCharsets.UTF_8));
        browser.upload("notes.md", "replaced".getBytes(StandardCharsets.UTF_8));
        browser.upload("NOTES.md", "replaced".getBytes(StandardCharsets.UTF_8));

        assertThat(names(browser)).containsExactly("notes.md");
        assertThat(files.readText(VirtualPath.parse("/notes.md"))).isEqualTo("my notes");
    }

    @Test
    void anUploadedZipFileIsKeptAsItIs() throws Exception {
        WorkspaceBrowser browser = browser();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
            zip.putNextEntry(new java.util.zip.ZipEntry("a.md"));
            zip.write("text".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        byte[] archive = out.toByteArray();

        browser.upload("pack.zip", archive);
        browser.upload("pack.zip", archive);

        assertThat(names(browser)).containsExactly("pack.zip");
        assertThat(files.read(VirtualPath.parse("/pack.zip"))).isEqualTo(archive);
        assertThat(files.unzip(VirtualPath.parse("/pack.zip"), VirtualPath.parse("/pack")).files()).isEqualTo(1);
    }

    @Test
    void anUploadedImageLandsInTheOpenFolder() throws Exception {
        WorkspaceBrowser browser = browser();
        browser.createFolder("refs");
        browser.open(entry(browser, "refs"));
        byte[] picture = TestImages.image(80, 60, "png");

        browser.upload("map.png", picture);

        assertThat(names(browser)).containsExactly("map.png");
        assertThat(files.read(VirtualPath.parse("/refs/map.png"))).isEqualTo(picture);
        assertThat(files.readImage(VirtualPath.parse("/refs/map.png")).width()).isEqualTo(80);
    }

    @Test
    void somethingThatOnlyLooksLikeAnImageIsNotUploaded() {
        WorkspaceBrowser browser = browser();
        byte[] fake = java.util.Arrays.copyOf(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}, 64);

        browser.upload("fake.png", fake);
        browser.upload("tool.bin", new byte[]{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13});

        assertThat(names(browser)).isEmpty();
    }

    @Test
    void anImageKeepsTheLimitsToo() throws Exception {
        write("/notes.md", "x");
        WorkspaceBrowser browser = browser();
        byte[] picture = TestImages.image(40, 40, "png");

        // the workspace is full of the other files: an image counts like any file
        WorkspaceLimits limits = LIMITS;
        for (int i = 0; i < limits.maxFiles() - 1; i++) {
            files.writeText(VirtualPath.parse("/f" + i + ".txt"), "x", false);
        }
        browser.upload("one-more.png", picture);

        assertThat(files.stat(VirtualPath.parse("/one-more.png"))).isNull();
        assertThat(files.getUsage().files()).isEqualTo(limits.maxFiles());
    }

    @Test
    void anUploadKeepsTheLimits() {
        WorkspaceBrowser browser = browser();
        WorkspaceLimits limits = LIMITS;

        browser.upload("big.txt", "x".repeat((int) limits.maxFileBytes() + 1).getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < limits.maxFiles() + 2; i++) {
            files.writeText(VirtualPath.parse("/f" + i + ".txt"), "x", false);
            if (files.getUsage().files() >= limits.maxFiles()) {
                break;
            }
        }
        browser.upload("one-more.txt", "x".getBytes(StandardCharsets.UTF_8));

        assertThat(files.stat(VirtualPath.parse("/big.txt"))).isNull();
        assertThat(files.stat(VirtualPath.parse("/one-more.txt"))).isNull();
        assertThat(files.getUsage().files()).isEqualTo(limits.maxFiles());
    }

    @Test
    void whileSomethingWorksOnTheFilesTheyAreOnlyToLookAt() throws Exception {
        busy.set(true);
        WorkspaceBrowser browser = browser();

        assertThat(browser.getNewFolderButton().isEnabled()).isFalse();
        assertThat(browser.getNewFileButton().isEnabled()).isFalse();
        assertThat(browser.getUpload().isEnabled()).isFalse();
        browser.createFolder("drafts");
        browser.upload("a.txt", "a".getBytes(StandardCharsets.UTF_8));

        assertThat(names(browser)).isEmpty();
        assertThat(browser.getClearButton().isEnabled()).isFalse();
    }
}
