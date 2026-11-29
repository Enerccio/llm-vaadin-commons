package com.github.enerccio.llm.commons.backup;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.DatabaseCheck;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.*;

/**
 * A database is checked before it is restored ({@code DatabaseCheck}), and a restore that fails on start puts the previous
 * database back instead of stopping the application ({@code Configuration.resolveDb}), on the platform's test schema.
 * Marginalia's test of the same name runs the cases on its own schema.
 */
class DatabaseRestoreCheckTest {

    /** The platform's test schema, with the core tables of the platform. */
    static final DatabaseCheck.Schema SCHEMA = new DatabaseCheck.Schema("classpath:platform-test-migration",
            DatabaseCheck.Schema.PLATFORM.coreTables());

    private static final String DB = "app.sqlite";

    @TempDir
    Path tempDir;

    private Configuration configuration;

    @BeforeEach
    void setUp() throws Exception {
        configuration = new Configuration();
        configuration.setFolder(tempDir.resolve("app").toFile());
        configuration.setDatabaseSchema(SCHEMA);
        configuration.afterPropertiesSet();
    }

    private File database(String name, Consumer<JdbcTemplate> setup) {
        File file = tempDir.resolve(name).toFile();
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource("jdbc:sqlite:" + file.getAbsolutePath(), true);
        dataSource.setDriverClassName("org.sqlite.JDBC");
        try {
            setup.accept(new JdbcTemplate(dataSource));
        } finally {
            dataSource.destroy();
        }
        return file;
    }

    private File migratedDatabase(String name, Consumer<JdbcTemplate> afterMigration) {
        return database(name, jdbc -> {
            new Flyway(DatabaseCheck.flywayConfiguration(jdbc.getDataSource(), SCHEMA)).migrate();
            afterMigration.accept(jdbc);
        });
    }

    private static List<String> tables(File file) {
        SingleConnectionDataSource dataSource = new SingleConnectionDataSource("jdbc:sqlite:" + file.getAbsolutePath(), true);
        try {
            return new JdbcTemplate(dataSource).queryForList("SELECT name FROM sqlite_master WHERE type = 'table'", String.class);
        } finally {
            dataSource.destroy();
        }
    }

    private File stageRestore(File source) throws Exception {
        File pending = new File(configuration.getFolder(), DB + Configuration.PENDING_RESTORE_SUFFIX);
        Files.copy(source.toPath(), pending.toPath());
        return pending;
    }

    private List<String> backupFolder(String prefix) {
        return Arrays.stream(configuration.getDatabaseBackupFolder().list()).filter(n -> n.startsWith(prefix)).toList();
    }

    @Test
    void acceptsMigratedDatabase() {
        File db = migratedDatabase("ok.sqlite", _ -> {
        });
        assertThatCode(() -> DatabaseCheck.check(db, SCHEMA)).doesNotThrowAnyException();
    }

    @Test
    void acceptsBackupOfWalDatabase() {
        File copy = tempDir.resolve("copy.sqlite").toFile();
        migratedDatabase("wal.sqlite", jdbc -> {
            jdbc.execute("PRAGMA journal_mode=WAL");
            jdbc.execute("VACUUM INTO '" + copy.getAbsolutePath() + "'");
        });
        assertThatCode(() -> DatabaseCheck.check(copy, SCHEMA)).doesNotThrowAnyException();
    }

    @Test
    void rejectsFileThatIsNotSqlite() throws Exception {
        File file = tempDir.resolve("text.sqlite").toFile();
        Files.writeString(file.toPath(), "definitely not a database, but long enough", StandardCharsets.UTF_8);
        assertThatThrownBy(() -> DatabaseCheck.check(file, SCHEMA))
                .isInstanceOf(DatabaseCheck.InvalidDatabaseException.class)
                .hasMessageContaining("not a SQLite database");
    }

    @Test
    void rejectsOtherSqliteDatabase() {
        File db = database("other.sqlite", jdbc -> jdbc.execute("CREATE TABLE notes (id INTEGER PRIMARY KEY, text TEXT)"));
        assertThatThrownBy(() -> DatabaseCheck.check(db, SCHEMA))
                .isInstanceOf(DatabaseCheck.InvalidDatabaseException.class)
                .hasMessageContaining("not a database of this application");
    }

    @Test
    void rejectsDatabaseOfNewerVersion() {
        File db = migratedDatabase("newer.sqlite", jdbc -> jdbc.update(
                "INSERT INTO flyway_schema_history (installed_rank, version, description, type, script, checksum, "
                        + "installed_by, execution_time, success) VALUES (999, '999', 'future', 'SQL', 'V999__future.sql', 0, '', 0, 1)"));
        assertThatThrownBy(() -> DatabaseCheck.check(db, SCHEMA))
                .isInstanceOf(DatabaseCheck.InvalidDatabaseException.class)
                .hasMessageContaining("newer version");
    }

    @Test
    void rejectsDatabaseWithFailedMigration() {
        File db = migratedDatabase("failed.sqlite", jdbc -> jdbc.update(
                "UPDATE flyway_schema_history SET success = 0 WHERE installed_rank = (SELECT max(installed_rank) FROM flyway_schema_history)"));
        assertThatThrownBy(() -> DatabaseCheck.check(db, SCHEMA))
                .isInstanceOf(DatabaseCheck.InvalidDatabaseException.class)
                .hasMessageContaining("failed migration");
    }

    @Test
    void restoresValidDatabaseOnStart() throws Exception {
        migratedDatabase("current.sqlite", jdbc -> jdbc.execute("CREATE TABLE current_marker (id INTEGER)"));
        Files.copy(tempDir.resolve("current.sqlite"), configuration.getFolder().toPath().resolve(DB));
        File pending = stageRestore(migratedDatabase("backup.sqlite", jdbc -> jdbc.execute("CREATE TABLE backup_marker (id INTEGER)")));

        configuration.resolveDb(DB);

        assertThat(pending).doesNotExist();
        assertThat(tables(configuration.getDatabaseFile())).contains("backup_marker").doesNotContain("current_marker");
        assertThat(backupFolder(Configuration.PRE_RESTORE_PREFIX)).hasSize(1);
        assertThat(backupFolder(Configuration.REJECTED_RESTORE_PREFIX)).isEmpty();
    }

    @Test
    void rejectsForeignDatabaseOnStartAndKeepsCurrent() throws Exception {
        migratedDatabase("current.sqlite", jdbc -> jdbc.execute("CREATE TABLE current_marker (id INTEGER)"));
        Files.copy(tempDir.resolve("current.sqlite"), configuration.getFolder().toPath().resolve(DB));
        File pending = stageRestore(database("other.sqlite", jdbc -> jdbc.execute("CREATE TABLE notes (id INTEGER)")));

        configuration.resolveDb(DB);

        assertThat(pending).doesNotExist();
        assertThat(tables(configuration.getDatabaseFile())).contains("current_marker");
        assertThat(backupFolder(Configuration.REJECTED_RESTORE_PREFIX)).hasSize(1);
        assertThat(backupFolder(Configuration.PRE_RESTORE_PREFIX)).isEmpty();
    }

    @Test
    void putsPreviousDatabaseBackWhenMigrationFails() throws Exception {
        migratedDatabase("current.sqlite", jdbc -> jdbc.execute("CREATE TABLE current_marker (id INTEGER)"));
        Files.copy(tempDir.resolve("current.sqlite"), configuration.getFolder().toPath().resolve(DB));
        // has the core tables and no history, so it passes the check and is baselined at V1, but V3 alters
        // resources, which it does not have
        File broken = database("broken.sqlite", jdbc -> {
            for (String table : DatabaseCheck.Schema.PLATFORM.coreTables()) {
                jdbc.execute("CREATE TABLE " + table + " (id INTEGER)");
            }
        });
        assertThatCode(() -> DatabaseCheck.check(broken, SCHEMA)).doesNotThrowAnyException();
        File pending = stageRestore(broken);

        configuration.resolveDb(DB);

        assertThat(pending).doesNotExist();
        assertThat(tables(configuration.getDatabaseFile())).contains("current_marker");
        assertThat(backupFolder(Configuration.REJECTED_RESTORE_PREFIX)).hasSize(1);
    }
}
