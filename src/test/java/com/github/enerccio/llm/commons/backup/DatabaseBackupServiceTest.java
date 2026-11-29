package com.github.enerccio.llm.commons.backup;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.service.DatabaseBackupService;
import com.github.enerccio.llm.commons.domain.service.DatabaseBackupService.DatabaseBackup;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The backups of the database through the service ({@code DatabaseBackupServiceImpl}): a backup is a database the check
 * accepts, an upload that is not one is refused, a restore is staged next to the database for the next start (what the
 * start does with it is {@link DatabaseRestoreCheckTest}) and can be cancelled, and only administrators do any of it.
 * <p>
 * A staged restore is always cancelled after the test: the next context of the fork would swap it in.
 */
class DatabaseBackupServiceTest extends PlatformTestBase {

    @Autowired
    private DatabaseBackupService backupService;

    @Autowired
    private Configuration configuration;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() throws Exception {
        loginAdmin();
    }

    @AfterEach
    void cancel() throws Exception {
        loginAdmin();
        backupService.cancelRestore();
        for (DatabaseBackup backup : backupService.getBackups()) {
            backupService.deleteBackup(backup);
        }
    }

    private File pending() {
        return new File(configuration.getDatabaseFile().getAbsolutePath() + Configuration.PENDING_RESTORE_SUFFIX);
    }

    @Test
    void aBackupIsADatabaseTheCheckAccepts() throws Exception {
        DatabaseBackup backup = backupService.createBackup();

        assertThat(backupService.getBackups()).extracting(DatabaseBackup::getName).contains(backup.getName());
        File file = backupService.getBackupFile(backup);
        assertThat(file).exists();
        assertThat(backup.getSize()).isEqualTo(file.length()).isPositive();
        assertThat(backupService.getDatabaseSize()).isPositive();
    }

    @Test
    void aRestoreIsStagedForTheNextStartAndCanBeCancelled() throws Exception {
        DatabaseBackup backup = backupService.createBackup();

        backupService.scheduleRestore(backup);

        assertThat(backupService.isRestorePending()).isTrue();
        assertThat(pending()).exists().hasSize(backupService.getBackupFile(backup).length());

        backupService.cancelRestore();

        assertThat(backupService.isRestorePending()).isFalse();
        assertThat(pending()).doesNotExist();
    }

    @Test
    void anUploadThatIsNoDatabaseIsRefused() throws Exception {
        File text = tempDir.resolve("notes.sqlite").toFile();
        Files.writeString(text.toPath(), "definitely not a database, but long enough", StandardCharsets.UTF_8);

        assertThatThrownBy(() -> backupService.importBackup("notes.sqlite", text)).isInstanceOf(IllegalArgumentException.class);
        assertThat(backupService.getBackups()).isEmpty();
    }

    @Test
    void anUploadedBackupCanBeRestored() throws Exception {
        File copy = backupService.getBackupFile(backupService.createBackup());
        File upload = tempDir.resolve("upload.sqlite").toFile();
        Files.copy(copy.toPath(), upload.toPath());

        DatabaseBackup imported = backupService.importBackup("upload.sqlite", upload);
        backupService.scheduleRestore(imported);

        assertThat(backupService.isRestorePending()).isTrue();
    }

    @Test
    void onlyAdministratorsHandleBackups() throws Exception {
        DatabaseBackup backup = backupService.createBackup();
        login();

        assertThatThrownBy(() -> backupService.createBackup()).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> backupService.getBackups()).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> backupService.scheduleRestore(backup)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> backupService.isRestorePending()).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> backupService.deleteBackup(backup)).isInstanceOf(SecurityException.class);
        assertThat(pending()).doesNotExist();
    }
}
