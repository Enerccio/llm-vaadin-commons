package com.github.enerccio.llm.commons.extensions;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.service.impl.OsgiServiceImpl;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.apache.commons.codec.digest.DigestUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.osgi.framework.Bundle;
import org.slf4j.Logger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Installing extensions ({@link OsgiServiceImpl} on a real Felix framework, in a folder of the test's own): an upload is
 * installed and started, a new version replaces the old one, an extension can be stopped and started without being
 * uninstalled (the flag file survives a restart), it has its own log, and an uninstall removes the JAR, the flag and the
 * log. Only administrators do any of it. The bundles are made by the test, a manifest without classes.
 */
class ExtensionInstallTest extends PlatformTestBase {

    private static final String NAME = "test.extension";

    @Autowired
    private ApplicationContext applicationContext;

    @TempDir
    Path home;

    private OsgiServiceImpl osgi;
    private File extensions;

    @BeforeEach
    void setUp() throws Exception {
        Configuration configuration = new Configuration();
        configuration.setFolder(home.toFile());
        configuration.afterPropertiesSet();
        osgi = new OsgiServiceImpl();
        applicationContext.getAutowireCapableBeanFactory().autowireBean(osgi);
        ReflectionTestUtils.setField(osgi, "configuration", configuration);
        osgi.afterPropertiesSet();
        extensions = new File(osgi.getExtensionsPath());
        osgi.start();
        loginAdmin();
    }

    @AfterEach
    void tearDown() throws Exception {
        osgi.stop();
    }

    private static byte[] bundle(String symbolicName, String version) throws Exception {
        Manifest manifest = new Manifest();
        Attributes main = manifest.getMainAttributes();
        main.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        main.putValue("Bundle-ManifestVersion", "2");
        main.putValue("Bundle-SymbolicName", symbolicName);
        main.putValue("Bundle-Version", version);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (JarOutputStream jar = new JarOutputStream(out, manifest)) {
            jar.flush();
        }
        return out.toByteArray();
    }

    private Bundle installed() {
        return osgi.getBundles().stream().filter(b -> NAME.equals(b.getSymbolicName())).findFirst().orElse(null);
    }

    @Test
    void anUploadIsInstalledAndStarted() throws Exception {
        byte[] data = bundle(NAME, "1.0.0");

        Bundle bundle = osgi.installPackage("My Extension!.jar", data);

        assertThat(bundle.getState()).isEqualTo(Bundle.ACTIVE);
        assertThat(new File(extensions, "My_Extension_.jar")).as("the name is made safe").exists();
        assertThat(osgi.findBundleByJar("My_Extension_.jar").getBundleId()).isEqualTo(bundle.getBundleId());
        assertThat(osgi.getSha256(bundle)).isEqualTo(DigestUtils.sha256Hex(data));
        assertThat(osgi.getInvalidExtensions()).isEmpty();
    }

    @Test
    void aNewVersionReplacesTheOld() throws Exception {
        osgi.installPackage("ext-1.0.jar", bundle(NAME, "1.0.0"));

        osgi.installPackage("ext-1.1.jar", bundle(NAME, "1.1.0"));

        assertThat(osgi.getBundles()).filteredOn(b -> NAME.equals(b.getSymbolicName())).singleElement()
                .satisfies(b -> assertThat(b.getVersion().toString()).isEqualTo("1.1.0"));
        assertThat(new File(extensions, "ext-1.0.jar")).doesNotExist();
        assertThat(new File(extensions, "ext-1.0.jar.old")).doesNotExist();
        assertThat(new File(extensions, "ext-1.1.jar")).exists();
    }

    @Test
    void anUploadThatIsNoBundleLeavesNothing() throws Exception {
        assertThatThrownBy(() -> osgi.installPackage("broken.jar", "not a jar".getBytes()))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> osgi.installPackage("plain.jar", bundle("", "1.0.0")))
                .hasMessageContaining("Not an OSGi bundle");

        assertThat(extensions.list((dir, name) -> name.endsWith(".jar") || name.endsWith(".tmp"))).isEmpty();
        assertThat(osgi.getBundles()).isEmpty();
    }

    @Test
    void aStoppedExtensionStaysStoppedOverARestart() throws Exception {
        Bundle bundle = osgi.installPackage("ext.jar", bundle(NAME, "1.0.0"));

        osgi.stopExtension(bundle);

        assertThat(osgi.isStopped(bundle)).isTrue();
        assertThat(new File(extensions, "ext.jar.STOPPED")).exists();
        assertThat(bundle.getState()).isNotEqualTo(Bundle.ACTIVE);

        osgi.restart();
        assertThat(installed().getState()).as("not started on the next start").isNotEqualTo(Bundle.ACTIVE);

        osgi.startExtension(installed());
        assertThat(installed().getState()).isEqualTo(Bundle.ACTIVE);
        assertThat(new File(extensions, "ext.jar.STOPPED")).doesNotExist();
    }

    @Test
    void anExtensionHasItsOwnLog() throws Exception {
        Bundle bundle = osgi.installPackage("ext.jar", bundle(NAME, "1.0.0"));
        Logger log = osgi.createLogger(bundle);

        log.info("hello {}", "there");
        log.warn("careful", new IllegalStateException("on purpose"));
        log.error("with {}", "an argument", new IllegalArgumentException("trailing"));

        String text = osgi.readLog(bundle, 1_000_000);
        assertThat(text).contains("hello there").contains("careful").contains("with an argument");
        assertThat(text).as("the stack trace of a call without arguments too").contains("IllegalStateException: on purpose")
                .contains("IllegalArgumentException: trailing");
        osgi.clearLog(bundle);
        assertThat(osgi.readLog(bundle, 10_000)).isEmpty();
    }

    @Test
    void anUninstallRemovesTheJarTheFlagAndTheLog() throws Exception {
        Bundle bundle = osgi.installPackage("ext.jar", bundle(NAME, "1.0.0"));
        osgi.createLogger(bundle).info("something");
        osgi.stopExtension(bundle);

        osgi.uninstallPackage(bundle);

        assertThat(osgi.getBundles()).isEmpty();
        assertThat(extensions.list((dir, name) -> name.startsWith("ext.jar"))).isEmpty();
    }

    @Test
    void twoVersionsInTheFolderStartOnlyTheNewest() throws Exception {
        osgi.stop();
        Files.write(new File(extensions, "a-old.jar").toPath(), bundle(NAME, "1.0.0"));
        Files.write(new File(extensions, "b-new.jar").toPath(), bundle(NAME, "2.0.0"));

        osgi.start();

        assertThat(osgi.getBundles()).singleElement().satisfies(b -> assertThat(b.getVersion().toString()).isEqualTo("2.0.0"));
        assertThat(new File(new File(extensions, "old-versions"), "a-old.jar")).exists();
    }

    @Test
    void onlyAdministratorsInstallAndManage() throws Exception {
        Bundle bundle = osgi.installPackage("ext.jar", bundle(NAME, "1.0.0"));
        login();

        assertThatThrownBy(() -> osgi.installPackage("other.jar", bundle("other", "1.0.0"))).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> osgi.stopExtension(bundle)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> osgi.uninstallPackage(bundle)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> osgi.readLog(bundle, 100)).isInstanceOf(SecurityException.class);
        assertThat(installed().getState()).isEqualTo(Bundle.ACTIVE);
    }
}
