package com.github.enerccio.llm.commons.utils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * Version and Git commit of the running build. The version comes from {@code META-INF/build-info/build-info.properties}
 * and the commit from {@code git.properties} (written by {@code git-commit-id-plugin}). The WAR filters the first one,
 * so while the app runs from {@code target/classes} (IDE, {@code mvn jetty:run}) the version is still a
 * {@code ${...}} placeholder and is reported as {@value #UNKNOWN_VERSION}.
 * <p>
 * The application names itself in the same file: {@value #NAME_KEY} (shown by the version footer, the login page and
 * the API), {@value #API_KEY_PREFIX_KEY} (what the keys of the HTTP API start with, {@link #getApiKeyPrefix()}),
 * {@value #MANUAL_KEY} (the published manual, {@link #getManualSite()}) and {@value #ID_KEY} ({@link #getId()}, the prefix of the names the platform stores or reads: settings,
 * cookies, browser storage, backup files). Without them the build is {@value #DEFAULT_NAME} / {@value #DEFAULT_ID}. An
 * application can also install its own at its start ({@link #install}, built by
 * {@link #load(String, String, String, String, ClassLoader)}).
 */
public final class BuildInfo {
    private static final Logger log = LoggerFactory.getLogger(BuildInfo.class);

    public static final String UNKNOWN_VERSION = "dev";
    public static final String DEFAULT_NAME = "LLM Vaadin Commons";
    public static final String DEFAULT_ID = "llmc";
    public static final String NAME_KEY = "application-name";
    public static final String ID_KEY = "application-id";
    public static final String MANUAL_KEY = "application-manual";
    public static final String API_KEY_PREFIX_KEY = "application-api-key-prefix";

    public static final String BUILD_INFO = "META-INF/build-info/build-info.properties";
    public static final String GIT_INFO = "git.properties";

    private static volatile BuildInfo current = loadDefault(BuildInfo.class.getClassLoader());

    private final String name;
    private final String id;
    private final String manualSite;
    private final String apiKeyPrefix;
    private final String version;
    private final String commit;
    private final String commitFull;
    private final String commitTime;
    private final String buildTime;

    BuildInfo(Properties build, Properties git) {
        this(value(build, NAME_KEY, DEFAULT_NAME), value(build, ID_KEY, DEFAULT_ID), build,
                value(build, ID_KEY, DEFAULT_ID), git);
    }

    /**
     * The build of the application {@code name} whose id is {@code keyPrefix}: the version is
     * {@code <keyPrefix>-version} and the build time {@code <keyPrefix>-build-timestamp} of {@code build}, the commit is
     * the {@code git.commit.*} of {@code git}.
     */
    public BuildInfo(String name, Properties build, String keyPrefix, Properties git) {
        this(name, keyPrefix, build, keyPrefix, git);
    }

    /**
     * The build of the application {@code name} with the id {@code id} ({@link #getId()}): the version is
     * {@code <keyPrefix>-version} and the build time {@code <keyPrefix>-build-timestamp} of {@code build}, the commit is
     * the {@code git.commit.*} of {@code git}.
     */
    public BuildInfo(String name, String id, Properties build, String keyPrefix, Properties git) {
        this.name = name == null || name.isBlank() ? DEFAULT_NAME : name;
        this.id = id == null || id.isBlank() ? DEFAULT_ID : id;
        String site = value(build, MANUAL_KEY, "");
        manualSite = site.isEmpty() || site.endsWith("/") ? site : site + "/";
        apiKeyPrefix = value(build, API_KEY_PREFIX_KEY, this.id);
        version = value(build, keyPrefix + "-version", UNKNOWN_VERSION);
        buildTime = value(build, keyPrefix + "-build-timestamp", null);
        commit = value(git, "git.commit.id.abbrev", null);
        commitFull = value(git, "git.commit.id.full", null);
        commitTime = value(git, "git.commit.time", null);
    }

    /** The build information of the running application. */
    public static BuildInfo current() {
        return current;
    }

    /**
     * Makes {@code info} the build every caller of {@link #current()} sees; an application on the platform calls it
     * once at its start (its {@code WebApplicationInitializer}), before the first page.
     */
    public static void install(BuildInfo info) {
        if (info == null) {
            throw new IllegalArgumentException("No build info");
        }
        current = info;
    }

    /**
     * Reads the build of the application {@code name} from the resources {@code buildResource} (the keys
     * {@code <keyPrefix>-version} and {@code <keyPrefix>-build-timestamp}) and {@code gitResource} (written by
     * {@code git-commit-id-plugin}) of the class loader; a missing resource gives no value.
     */
    public static BuildInfo load(String name, String buildResource, String keyPrefix, String gitResource,
                                 ClassLoader classLoader) {
        return new BuildInfo(name, load(buildResource, classLoader), keyPrefix, load(gitResource, classLoader));
    }

    /** The build that {@value #BUILD_INFO} of the class loader describes, with its name and id. */
    static BuildInfo loadDefault(ClassLoader classLoader) {
        return new BuildInfo(load(BUILD_INFO, classLoader), load(GIT_INFO, classLoader));
    }

    /**
     * The short id of the application ({@value #DEFAULT_ID} unless the build or {@link #install} says another): the
     * prefix of what the platform stores or reads under a name, so that two applications on one host or one browser do
     * not mix them up and an application keeps its names when it moves to a new platform version. The settings are
     * {@code <id>.<name>} (system property) or {@code <ID>_<NAME>} (environment), the browser storage keys
     * {@code <id>.<name>}, the saved-login cookies {@code _<id>_rememberMe_*}, the database backups {@code <id>-*}, the
     * label of the derived secret keys {@code <id>:} unless the configuration sets another.
     */
    public String getId() {
        return id;
    }

    /**
     * The root of the published manual of the application ({@value #MANUAL_KEY}, ending with {@code /}): the English
     * user guide is {@code <site>user/}, a translation {@code <site><language>/user/}; empty when the application has
     * none (then the links of the help assistant are paths only).
     */
    public String getManualSite() {
        return manualSite;
    }

    /**
     * What the keys of the HTTP API start with, before the {@code _} ({@value #API_KEY_PREFIX_KEY}; the id when it is not
     * set). Keys that were given out keep working only while it stays the same.
     */
    public String getApiKeyPrefix() {
        return apiKeyPrefix;
    }

    /** The name of the setting {@code name} of this application: {@code <id>.<name>}. */
    public String setting(String name) {
        return id + "." + name;
    }

    /**
     * The name of the application ({@value #DEFAULT_NAME} unless another one was {@link #install installed}).
     */
    public String getName() {
        return name;
    }

    /** The version of the application. */
    public String getVersion() {
        return version;
    }

    /**
     * Abbreviated commit id, {@code null} when the build had no Git information.
     */
    public String getCommit() {
        return commit;
    }

    /** The full commit id, {@code null} when the build had no Git information. */
    public String getCommitFull() {
        return commitFull;
    }

    /** The time of the commit, {@code null} when the build had no Git information. */
    public String getCommitTime() {
        return commitTime;
    }

    /** The time of the build. */
    public String getBuildTime() {
        return buildTime;
    }

    /**
     * {@code 1.4.0 (93ec118)}, only the version when the commit is not known.
     */
    public String getShortText() {
        return commit == null ? version : version + " (" + commit + ")";
    }

    /**
     * {@code Name 1.4.0 (93ec118)}: the name and {@link #getShortText()}.
     */
    public String getNamedShortText() {
        return name + " " + getShortText();
    }

    /**
     * Everything known, one item per line, for a tooltip.
     */
    public String getDetailText() {
        StringBuilder sb = new StringBuilder(name).append(' ').append(version);
        if (commitFull != null) {
            sb.append("\nCommit ").append(commitFull);
        }
        if (commitTime != null) {
            sb.append("\nCommitted ").append(commitTime);
        }
        if (buildTime != null) {
            sb.append("\nBuilt ").append(buildTime);
        }
        return sb.toString();
    }

    private static String value(Properties properties, String key, String fallback) {
        String value = properties.getProperty(key);
        // an unfiltered placeholder (${project.version}) is no value
        if (value == null || value.isBlank() || value.contains("${")) {
            return fallback;
        }
        return value.trim();
    }

    private static Properties load(String resource, ClassLoader classLoader) {
        Properties properties = new Properties();
        if (resource == null || classLoader == null) {
            return properties;
        }
        try (InputStream in = classLoader.getResourceAsStream(resource)) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException e) {
            log.warn("Cannot read {}", resource, e);
        }
        return properties;
    }

}
