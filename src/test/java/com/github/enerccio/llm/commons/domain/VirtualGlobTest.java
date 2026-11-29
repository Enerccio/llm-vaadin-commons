package com.github.enerccio.llm.commons.domain;

import com.github.enerccio.llm.commons.domain.service.agent.VirtualFileException;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualGlob;
import com.github.enerccio.llm.commons.domain.service.agent.VirtualPath;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The file patterns of the model's tools ({@link VirtualGlob}): by name at any depth without a {@code /}, by the path below the
 * folder with one, {@code *}, {@code **}, {@code ?}, sets and alternatives, without case, and the patterns that are refused.
 */
class VirtualGlobTest {

    private static boolean matches(String glob, String base, String path) {
        return VirtualGlob.parse(glob).matches(VirtualPath.parse(base), VirtualPath.parse(path));
    }

    @Test
    void aPatternWithoutASlashMatchesTheNameAtAnyDepth() {
        assertThat(matches("*.md", "/", "/plot.md")).isTrue();
        assertThat(matches("*.md", "/", "/notes/deep/plot.md")).isTrue();
        assertThat(matches("*.md", "/", "/notes/plot.txt")).isFalse();
        assertThat(matches("PLOT.MD", "/", "/notes/plot.md")).as("without case").isTrue();
    }

    @Test
    void aPatternWithASlashMatchesThePathBelowTheFolder() {
        assertThat(matches("chapters/*.md", "/book", "/book/chapters/one.md")).isTrue();
        assertThat(matches("chapters/*.md", "/book", "/book/chapters/part/one.md")).as("* stops at /").isFalse();
        assertThat(matches("chapters/**", "/book", "/book/chapters/part/one.md")).isTrue();
        assertThat(matches("**/draft-*", "/book", "/book/draft-1")).as("**/ is also no folder").isTrue();
        assertThat(matches("**/draft-*", "/book", "/book/a/b/draft-2")).isTrue();
        assertThat(matches("/chapters/*.md", "/book", "/book/chapters/one.md")).as("a leading / is the folder").isTrue();
    }

    @Test
    void onlyWhatIsBelowTheFolderIsMatched() {
        assertThat(matches("*", "/book", "/book")).as("the folder itself").isFalse();
        assertThat(matches("*", "/book", "/other/file")).isFalse();
        assertThat(matches("*", "/book", "/bookshelf/file")).isFalse();
    }

    @Test
    void questionMarksSetsAndAlternatives() {
        assertThat(matches("part-?.md", "/", "/part-1.md")).isTrue();
        assertThat(matches("part-?.md", "/", "/part-10.md")).isFalse();
        assertThat(matches("part-[0-3].md", "/", "/part-2.md")).isTrue();
        assertThat(matches("part-[!0-3].md", "/", "/part-2.md")).isFalse();
        assertThat(matches("part-[!0-3].md", "/", "/part-7.md")).isTrue();
        assertThat(matches("*.{md,txt}", "/", "/a.txt")).isTrue();
        assertThat(matches("*.{md,txt}", "/", "/a.json")).isFalse();
        assertThat(matches("a,b", "/", "/a,b")).as("a comma outside braces is a comma").isTrue();
    }

    @Test
    void theCharactersOfRegularExpressionsAreLiterals() {
        assertThat(matches("a+b (1).md", "/", "/a+b (1).md")).isTrue();
        assertThat(matches("a.md", "/", "/abmd")).isFalse();
        assertThat(matches("\\{a}.md", "/", "/{a}.md")).as("an escaped brace").isTrue();
        assertThat(matches("\\{a}.md", "/", "/a.md")).isFalse();
    }

    @Test
    void blankIsNoFilterAndBrokenPatternsAreRefused() {
        assertThat(VirtualGlob.parse(null)).isNull();
        assertThat(VirtualGlob.parse("  ")).isNull();
        assertThatThrownBy(() -> VirtualGlob.parse("part-[0-3.md")).isInstanceOf(VirtualFileException.class).hasMessageContaining("[");
        assertThatThrownBy(() -> VirtualGlob.parse("*.{md,txt")).isInstanceOf(VirtualFileException.class).hasMessageContaining("{");
        assertThatThrownBy(() -> VirtualGlob.parse("a".repeat(VirtualGlob.MAX_LENGTH + 1))).isInstanceOf(VirtualFileException.class);
    }
}
