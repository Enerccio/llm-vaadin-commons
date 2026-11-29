package com.github.enerccio.llm.commons.instruct;

import com.github.enerccio.llm.commons.instruct.fixtures.bad.BadPlugin;
import com.github.enerccio.llm.commons.instruct.fixtures.good.GoodPlugin;
import com.github.enerccio.llm.commons.instruct.verify.ExtensionVerification;
import com.github.enerccio.llm.commons.instruct.verify.ExtensionVerifier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.osgi.framework.Bundle;
import org.osgi.framework.Version;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The check of an extension's decorators against the application ({@link ExtensionVerifier}, {@code ContextInterpreter},
 * {@code ContextValue}): the classes of a JAR of the test's plugin classes, served by a fake bundle, against the woven
 * {@code ConfirmDialog}.
 */
class ExtensionVerifierTest {

    @TempDir
    Path folder;

    /** The test classes of the package of the plugin, nested ones included. */
    private static List<Class<?>> classesOf(Class<?> plugin) {
        List<Class<?>> classes = new ArrayList<>();
        classes.add(plugin);
        classes.addAll(List.of(plugin.getDeclaredClasses()));
        return classes;
    }

    private static String entry(Class<?> type) {
        return type.getName().replace('.', '/') + ".class";
    }

    private File jar(Class<?> plugin) throws IOException {
        File jar = folder.resolve(plugin.getSimpleName() + ".jar").toFile();
        try (JarOutputStream out = new JarOutputStream(new FileOutputStream(jar))) {
            for (Class<?> type : classesOf(plugin)) {
                out.putNextEntry(new JarEntry(entry(type)));
                try (InputStream in = type.getClassLoader().getResourceAsStream(entry(type))) {
                    in.transferTo(out);
                }
                out.closeEntry();
            }
        }
        return jar;
    }

    /** A bundle that serves the classes of the test class path. */
    private static Bundle bundle(String name) {
        ClassLoader loader = ExtensionVerifierTest.class.getClassLoader();
        return (Bundle) Proxy.newProxyInstance(loader, new Class<?>[]{Bundle.class}, (proxy, method, args) -> switch (method.getName()) {
            case "getEntry" -> loader.getResource((String) args[0]);
            case "loadClass" -> Class.forName((String) args[0], false, loader);
            case "getSymbolicName" -> name;
            case "getVersion" -> new Version(1, 0, 0);
            case "toString" -> name;
            case "hashCode" -> name.hashCode();
            case "equals" -> proxy == args[0];
            default -> null;
        });
    }

    private ExtensionVerification verify(Class<?> plugin) throws IOException {
        return new ExtensionVerifier(ExtensionVerifierTest.class.getClassLoader()).verify(bundle(plugin.getSimpleName()), jar(plugin));
    }

    @Test
    void decoratorsThatAskForWhatTheClassHasPass() throws IOException {
        ExtensionVerification verification = verify(GoodPlugin.class);

        assertThat(verification.errors()).isEmpty();
        assertThat(verification.valid()).isTrue();
    }

    @Test
    void everyWrongRequestIsReported() throws IOException {
        ExtensionVerification verification = verify(BadPlugin.class);

        assertThat(verification.valid()).isFalse();
        String errors = String.join("\n", verification.errors());
        assertThat(errors).contains("noSuchMethod");
        assertThat(errors).contains("NoSuchDialog");
        assertThat(errors).contains("nope");
        assertThat(errors).contains("missing");
        assertThat(verification.errors()).as("the return asked in onMethodEnter, the wrong types of the return and of a local")
                .hasSizeGreaterThanOrEqualTo(7);
    }

    @Test
    void aClassThatIsNotInTheBundleIsAnError() throws IOException {
        File jar = jar(GoodPlugin.class);
        Bundle empty = (Bundle) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{Bundle.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getSymbolicName" -> "empty";
                    case "getVersion" -> new Version(1, 0, 0);
                    case "loadClass" -> throw new ClassNotFoundException((String) args[0]);
                    default -> null;
                });

        ExtensionVerification verification = new ExtensionVerifier(getClass().getClassLoader()).verify(empty, jar);

        assertThat(verification.valid()).isFalse();
        assertThat(verification.errors()).anySatisfy(e -> assertThat(e).contains("not in the installed bundle"));
    }

    @Test
    void theReportIsWrittenNextToTheJar() throws IOException {
        File jar = jar(BadPlugin.class);
        ExtensionVerification verification = verify(BadPlugin.class);

        ExtensionVerifier.writeReport(jar, verification);

        assertThat(ExtensionVerifier.reportFile(jar, false)).exists();
        ExtensionVerifier.deleteReports(jar);
        assertThat(ExtensionVerifier.reportFile(jar, false)).doesNotExist();
    }
}
