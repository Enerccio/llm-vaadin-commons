package com.github.enerccio.llm.commons.instruct;

import com.github.enerccio.llm.commons.Configuration;

import net.bytebuddy.description.type.TypeDescription;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The {@code @PublicAPI} declarations of the library's own {@code @Extendable} classes; {@code from} is the library's
 * version. An application runs the same checks on its classes with its own subclass of
 * {@link PublicAPISignatureContract}.
 */
class PublicAPISignatureTest extends PublicAPISignatureContract {

    @Override
    protected List<Path> classRoots() {
        return List.of(PublicAPISignatures.classesOf(Configuration.class));
    }

    @Override
    protected int minimumExtendableClasses() {
        return 30;
    }

    /**
     * The Maven build weaves {@code target/classes} before the tests ({@code BuildTimeWeaver} in
     * {@code process-classes}, which the property says); a run of the IDE on its own classes skips this.
     */
    @Test
    void theBuildWeavesEveryExtendableClass() {
        assumeTrue(Boolean.getBoolean("llmc.test.woven"), "not a Maven run");
        List<TypeDescription> extendable = PublicAPISignatures.extendableTypes(PublicAPISignatures.pool(), classRoots());

        assertThat(extendable.stream().filter(type -> !BuildTimeWeaver.isWoven(type)).map(TypeDescription::getName))
                .as("@Extendable classes without the hooks").isEmpty();
    }
}
