package com.github.enerccio.llm.commons;

import com.github.enerccio.llm.commons.utils.BuildInfo;

import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.utils.ClientAddressResolver;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.configuration.ClassicConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.sqlite.SQLiteDataSource;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * The installation's configuration: the application folder and its subfolders, the database file, the secret key that encrypts the stored
 * secrets and derives the keys of {@link #hmac}, the saved login and the cookies. A Spring bean set from the application's XML; it prepares
 * the folders and the key when it starts.
 */
public class Configuration implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(Configuration.class);

    public static final String PENDING_RESTORE_SUFFIX = ".restore";
    public static final String PRE_RESTORE_PREFIX = "pre-restore-";
    public static final String REJECTED_RESTORE_PREFIX = "rejected-restore-";
    public static final String PRE_MIGRATION_PREFIX = "pre-migration-";
    /**
     * How many copies made before a migration are kept, older ones are deleted.
     */
    private static final int PRE_MIGRATION_KEEP = 3;
    private static final String[] SQLITE_SIDE_FILES = {"-wal", "-shm"};
    public static final String SECRET_KEY_FILE = "secret.key";
    public static final String ENCRYPTED_PREFIX = "enc:";
    private static final String CIPHER = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH = 128;
    private static final String HMAC = "HmacSHA256";
    private static final int HMAC_BYTES = 16;

    private final SecureRandom random = new SecureRandom();

    private Long persistentLoginInfoTTL = 60 * 60 * 24 * 30L;
    private boolean allowPersistentLogin = true;
    private ClientAddressResolver clientAddressResolver = new ClientAddressResolver(null);
    private File folder;
    private String defaultFolderName = "." + BuildInfo.current().getId();
    private String secretLabel;
    private DatabaseCheck.Schema databaseSchema = DatabaseCheck.Schema.PLATFORM;
    private File dataFolder;
    private File databaseBackupFolder;
    private File databaseFile;
    private boolean saveAsyncStacks = false;
    private SecretKeySpec secretKey;
    private String cookieNamespace = "";

    /** How long a saved login (the "remember me" cookie) stays valid, in seconds. */
    public Long getPersistentLoginInfoTTL() {
        return persistentLoginInfoTTL;
    }

    /** Sets how long a saved login stays valid; {@code null} (an empty setting) keeps the default. */
    public void setPersistentLoginInfoTTL(Long persistentLoginInfoTTL) {
        // an empty setting (an environment variable set to nothing) keeps the default
        if (persistentLoginInfoTTL != null) {
            this.persistentLoginInfoTTL = persistentLoginInfoTTL;
        }
    }

    /** Whether the login page offers to save the login. */
    public boolean isAllowPersistentLogin() {
        return allowPersistentLogin;
    }

    /** Sets whether the login page offers to save the login. */
    public void setAllowPersistentLogin(boolean allowPersistentLogin) {
        this.allowPersistentLogin = allowPersistentLogin;
    }

    /**
     * Reverse proxies whose {@code X-Forwarded-For} header is believed, comma separated addresses or CIDR ranges.
     * Empty (the default): the header is ignored and the client address is the one of the connection.
     */
    public void setTrustedProxies(String trustedProxies) {
        this.clientAddressResolver = new ClientAddressResolver(trustedProxies);
    }

    /**
     * The name of the application in the names of its cookies (the saved login), so that two applications on the
     * platform on one host (cookies are scoped to the host, not to the port) do not read or delete each other's.
     * Empty (the default): no namespace in the names.
     */
    public String getCookieNamespace() {
        return cookieNamespace;
    }

    /** Sets the namespace of the cookie names, see {@link #getCookieNamespace()}; {@code null} is none. */
    public void setCookieNamespace(String cookieNamespace) {
        this.cookieNamespace = cookieNamespace == null ? "" : cookieNamespace.trim();
    }

    /** Finds the address of the client of a request, believing {@code X-Forwarded-For} only from the trusted proxies. */
    public ClientAddressResolver getClientAddressResolver() {
        return clientAddressResolver;
    }

    /** The application folder, where the database, the secret key and the data of the users are. */
    public File getFolder() {
        return folder;
    }

    /**
     * Overrides the application folder (default {@code ~/.<id>}): a setting of the application (in its Spring XML), and tests keep data in a temp folder with it. {@code null} (an empty setting) keeps
     * the default.
     */
    public void setFolder(File folder) {
        this.folder = folder;
    }

    /**
     * The name of the application folder in the user's home when no folder is set (default {@code .<id>}, {@link BuildInfo#getId()}):
     * each application on the platform has its own.
     */
    public void setDefaultFolderName(String defaultFolderName) {
        this.defaultFolderName = defaultFolderName;
    }

    /**
     * The label the keys of {@link #hmac} are derived under ({@code <label>:<purpose>}); default the application's id
     * ({@link BuildInfo#getId()}). An application that moves to a new id and wants to keep its identifiers sets the
     * old one.
     */
    public String getSecretLabel() {
        return secretLabel == null || secretLabel.isBlank() ? BuildInfo.current().getId() : secretLabel;
    }

    /** Sets the label the keys of {@link #hmac} are derived under, see {@link #getSecretLabel()}. */
    public void setSecretLabel(String secretLabel) {
        this.secretLabel = secretLabel;
    }

    /**
     * The migrations and the core tables of the application's database (default {@link DatabaseCheck.Schema#PLATFORM}):
     * the start, a restore and the pre-migration backup check a database against it.
     */
    public DatabaseCheck.Schema getDatabaseSchema() {
        return databaseSchema;
    }

    /** Sets the migrations and the core tables of the application's database, see {@link #getDatabaseSchema()}. */
    public void setDatabaseSchema(DatabaseCheck.Schema databaseSchema) {
        this.databaseSchema = databaseSchema;
    }

    /** The Flyway configuration of the application database (the {@code flyway} bean). */
    public ClassicConfiguration flywayConfiguration(DataSource dataSource) {
        return DatabaseCheck.flywayConfiguration(dataSource, databaseSchema);
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        if (folder == null) {
            folder = new File(System.getProperty("user.home"), defaultFolderName);
        }
        if (!folder.exists() && !folder.mkdirs()) {
            throw new RuntimeException("Cannot create folder " + folder.getAbsolutePath());
        }

        dataFolder = new File(folder, "data");
        if (!dataFolder.exists())
            dataFolder.mkdirs();

        databaseBackupFolder = new File(folder, "db-backups");
        if (!databaseBackupFolder.exists())
            databaseBackupFolder.mkdirs();

        secretKey = loadOrCreateSecretKey(new File(folder, SECRET_KEY_FILE));
    }

    /**
     * Key for secrets stored in the database (API keys). Generated on the first start and kept outside the database,
     * so database backups alone don't reveal the secrets.
     */
    private SecretKeySpec loadOrCreateSecretKey(File keyFile) throws IOException, GeneralSecurityException {
        if (!keyFile.exists()) {
            // 256 random bits (a UUID has only 122)
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            createOwnerOnly(keyFile.toPath(), Base64.getEncoder().encodeToString(bytes));
            log.info("Generated secret key {}", keyFile.getAbsolutePath());
        }
        warnWhenReadableByOthers(keyFile.toPath());
        String key = Files.readString(keyFile.toPath(), StandardCharsets.UTF_8).trim();
        if (key.isEmpty()) {
            throw new IllegalStateException("Secret key file " + keyFile.getAbsolutePath() + " is empty");
        }
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
        return new SecretKeySpec(hash, "AES");
    }

    /**
     * Writes the file readable by its owner only (mode 600) from the start, so the key is never briefly readable by
     * others. A file system without POSIX permissions (Windows) gets the plain file. The folder itself is left alone:
     * in Docker it is a bind mount that the host user must still be able to open (backups).
     */
    static void createOwnerOnly(java.nio.file.Path path, String content) throws IOException {
        try {
            Files.createFile(path, java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
                    java.nio.file.attribute.PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException e) {
            // no POSIX attributes on this file system
        }
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    /**
     * Logs a warning when the key file of an existing installation can be read by the group or everyone. Nothing is
     * changed: the file may be shared on purpose (a bind mount read by a host user or group).
     */
    static boolean warnWhenReadableByOthers(java.nio.file.Path path) {
        try {
            Set<java.nio.file.attribute.PosixFilePermission> permissions = Files.getPosixFilePermissions(path);
            boolean open = permissions.contains(java.nio.file.attribute.PosixFilePermission.GROUP_READ)
                    || permissions.contains(java.nio.file.attribute.PosixFilePermission.OTHERS_READ);
            if (open) {
                log.warn("Secret key {} can be read by other users of this computer, it protects the API keys in the "
                        + "database. Restrict it with: chmod 600 {}", path, path);
            }
            return open;
        } catch (UnsupportedOperationException | IOException e) {
            return false;
        }
    }

    /** Whether a stored value is one that {@code encrypt} made (it starts with the prefix of encrypted values). */
    public boolean isEncrypted(String value) {
        return value != null && value.startsWith(ENCRYPTED_PREFIX);
    }

    /**
     * Encrypts a secret with the installation key, returns {@code enc:<base64 of iv + ciphertext>}. A value that is already
     * encrypted is returned as it is (also one of another installation's key, restored from its backup: it stays readable with
     * that key); a value that only starts with {@code enc:} without being an encrypted one (a secret someone typed) is
     * encrypted, so it is never stored in plain text.
     */
    public String encrypt(String value) {
        if (value == null || value.isEmpty() || isCiphertext(value)) {
            return value;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(TAG_LENGTH, iv));
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] result = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, result, 0, iv.length);
            System.arraycopy(encrypted, 0, result, iv.length, encrypted.length);
            return ENCRYPTED_PREFIX + Base64.getEncoder().encodeToString(result);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot encrypt secret", e);
        }
    }

    /** The prefix and then base64 of at least an IV and a GCM tag: what {@link #encrypt} makes, with whatever key. */
    private boolean isCiphertext(String value) {
        if (!isEncrypted(value)) {
            return false;
        }
        try {
            return Base64.getDecoder().decode(value.substring(ENCRYPTED_PREFIX.length())).length >= IV_LENGTH + TAG_LENGTH / 8;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Decrypts a value from {@link #encrypt}. A value without the prefix is returned as it is (not migrated yet), a
     * value encrypted with another key (database from another installation) is returned as {@code null}.
     */
    public String decrypt(String value) {
        if (!isEncrypted(value)) {
            return value;
        }
        try {
            byte[] data = Base64.getDecoder().decode(value.substring(ENCRYPTED_PREFIX.length()));
            Cipher cipher = Cipher.getInstance(CIPHER);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(TAG_LENGTH, data, 0, IV_LENGTH));
            return new String(cipher.doFinal(data, IV_LENGTH, data.length - IV_LENGTH), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            log.warn("Cannot decrypt secret, was it encrypted with a different {}?", SECRET_KEY_FILE, e);
            return null;
        }
    }

    /**
     * A keyed hash of the data for the purpose, with a key derived from the installation key: the same data gives the
     * same value in this installation, an unrelated one in any other, and the value reveals nothing about the data.
     * For identifiers that leave the application and must not be guessable from the ones inside (see
     * {@code InferenceSession}).
     *
     * @return the first 128 bits as lower case hex, 32 characters
     */
    public String hmac(String purpose, String data) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(secretKey.getEncoded(), HMAC));
            byte[] subkey = mac.doFinal((getSecretLabel() + ":" + purpose).getBytes(StandardCharsets.UTF_8));
            mac.init(new SecretKeySpec(subkey, HMAC));
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)), 0, HMAC_BYTES);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Cannot compute the hash", e);
        }
    }

    /**
     * The JDBC URL of the database file {@code db} in the application folder. Applies a restore that is waiting for the restart and backs
     * the database up before a migration first.
     */
    public String resolveDb(String db) throws IOException {
        databaseFile = new File(folder, db);
        applyPendingRestore(databaseFile);
        backupBeforeMigration(databaseFile);
        return jdbcUrl(databaseFile);
    }

    /**
     * Flyway rolls back a migration that fails, but not one that succeeded and turned out wrong, and an older version
     * refuses a database from a newer one. So before an upgrade migrates an existing database, a consistent copy of
     * it is put in the backup folder (it shows up in Admin - Database Backups and can be restored from there). Done
     * before the connection pool exists, nothing else uses the file yet.
     * <p>
     * A copy that can't be made is logged, not fatal: a desktop user with a full disk should still get to the
     * application.
     */
    private void backupBeforeMigration(File db) {
        try {
            Optional<String> from = DatabaseCheck.pendingMigrationFrom(db, databaseSchema);
            if (from.isEmpty()) {
                return;
            }
            String timestamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
            String prefix = PRE_MIGRATION_PREFIX + timestamp + "-V" + from.get() + "-";
            File target = new File(databaseBackupFolder, prefix + db.getName());
            for (int counter = 1; target.exists(); counter++) {
                target = new File(databaseBackupFolder, prefix + counter + "-" + db.getName());
            }
            try (Connection connection = DriverManager.getConnection(jdbcUrl(db));
                 Statement statement = connection.createStatement()) {
                statement.execute("VACUUM INTO '" + target.getAbsolutePath().replace("'", "''") + "'");
            }
            log.warn("The database is at version {} and is going to be migrated, a copy was saved to {}", from.get(),
                    target.getAbsolutePath());
            deleteOldPreMigrationCopies();
        } catch (Exception e) {
            log.error("Could not save a copy of the database before migrating it, continuing without it", e);
        }
    }

    private void deleteOldPreMigrationCopies() throws IOException {
        File[] copies = databaseBackupFolder.listFiles(f -> f.isFile() && f.getName().startsWith(PRE_MIGRATION_PREFIX)
                && f.getName().endsWith(".sqlite"));
        if (copies == null || copies.length <= PRE_MIGRATION_KEEP) {
            return;
        }
        // the names start with a sortable timestamp
        Arrays.sort(copies, Comparator.comparing(File::getName).reversed());
        for (int i = PRE_MIGRATION_KEEP; i < copies.length; i++) {
            Files.deleteIfExists(copies[i].toPath());
            log.info("Deleted old pre-migration database copy {}", copies[i].getName());
        }
    }

    private static String jdbcUrl(File db) {
        return "jdbc:sqlite:" + db.getAbsolutePath() + "?busy_timeout=10000&journal_mode=WAL";
    }

    /**
     * The URL of the connections for read-write transactions (see {@code ReadWriteRoutingDataSource}): they begin with
     * the write lock, so writers wait for each other for the busy timeout instead of failing when a connection that
     * has read tries to write after another one has committed. {@link #resolveDb} must have run before.
     */
    public String resolveWriteDb() {
        return jdbcUrl(databaseFile) + "&transaction_mode=IMMEDIATE";
    }

    /**
     * Restore can't be done on live database, so it is staged next to database file and swapped in before
     * datasource is created. Current database (with its WAL files) is kept in backup folder.
     * <p>
     * The staged file is checked first ({@link DatabaseCheck}) and migrated right after the swap. When it is not a
     * usable database of the application or the migration fails, the previous database is put back, so the application still
     * starts, and the rejected file is kept in the backup folder as {@code rejected-restore-*}.
     */
    private void applyPendingRestore(File db) throws IOException {
        File pending = new File(db.getAbsolutePath() + PENDING_RESTORE_SUFFIX);
        if (!pending.exists()) {
            return;
        }
        String timestamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        File rejected = new File(databaseBackupFolder, REJECTED_RESTORE_PREFIX + timestamp + "-" + db.getName());

        try {
            DatabaseCheck.check(pending, databaseSchema);
        } catch (DatabaseCheck.InvalidDatabaseException e) {
            Files.move(pending.toPath(), rejected.toPath(), StandardCopyOption.REPLACE_EXISTING);
            log.error("Database restore rejected, {}. The current database is kept, the rejected file was moved to {}",
                    e.getMessage(), rejected.getAbsolutePath());
            return;
        }

        File preRestore = new File(databaseBackupFolder, PRE_RESTORE_PREFIX + timestamp + "-" + db.getName());
        boolean hadDatabase = db.exists();
        if (hadDatabase) {
            moveWithSideFiles(db, preRestore);
        }
        Files.move(pending.toPath(), db.toPath(), StandardCopyOption.REPLACE_EXISTING);

        try {
            migrate(db);
        } catch (Exception e) {
            moveWithSideFiles(db, rejected);
            if (hadDatabase) {
                moveWithSideFiles(preRestore, db);
            }
            log.error("Restored database failed to migrate, the previous database was put back. The rejected file was "
                    + "moved to {}", rejected.getAbsolutePath(), e);
            return;
        }
        log.warn("Database restored from pending backup, previous database moved to {}", preRestore.getAbsolutePath());
    }

    /**
     * Migrates the restored database before the application uses it, so a failure can still be rolled back.
     */
    private void migrate(File db) throws SQLException {
        SQLiteDataSource dataSource = new SQLiteDataSource();
        dataSource.setUrl(jdbcUrl(db));
        Flyway flyway = new Flyway(DatabaseCheck.flywayConfiguration(dataSource, databaseSchema));
        flyway.migrate();
        // the WAL is checkpointed and the files released when the last connection closes
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA wal_checkpoint(TRUNCATE)");
        }
    }

    private static void moveWithSideFiles(File from, File to) throws IOException {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING);
        for (String suffix : SQLITE_SIDE_FILES) {
            File sideFile = new File(from.getAbsolutePath() + suffix);
            File target = new File(to.getAbsolutePath() + suffix);
            if (sideFile.exists()) {
                Files.move(sideFile.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.deleteIfExists(target.toPath());
            }
        }
    }

    /** The database file, set by {@link #resolveDb}. */
    public File getDatabaseFile() {
        return databaseFile;
    }

    /** The folder of the database backups. */
    public File getDatabaseBackupFolder() {
        return databaseBackupFolder;
    }

    /** The folder of the users' files, one subfolder per user. */
    public File getDataFolder() {
        return dataFolder;
    }

    /** The folder of the files of a user (by login), created when it does not exist yet. */
    public File getUserDataFolder(User user) {
        File file = new File(dataFolder, user.getLogin());
        if (!file.exists())
            file.mkdirs();
        return file;
    }

    /** The folder of the images of a user, created when it does not exist yet. */
    public File getImagesFolder(User user) {
        File file = new File(getUserDataFolder(user), "images");
        if (!file.exists())
            file.mkdirs();
        return file;
    }

    /** The folder of the stored files (resources) of a user, created when it does not exist yet. */
    public File getResourcesFolder(User user) {
        File file = new File(getUserDataFolder(user), "resources");
        if (!file.exists())
            file.mkdirs();
        return file;
    }

    /**
     * Whether work started on another thread keeps the stack of the code that started it, for the log of its failure (slower; for
     * development).
     */
    public boolean isSaveAsyncStacks() {
        return saveAsyncStacks;
    }

    /** Sets whether work started on another thread keeps the stack of the code that started it. */
    public void setSaveAsyncStacks(boolean saveAsyncStacks) {
        this.saveAsyncStacks = saveAsyncStacks;
    }
}
