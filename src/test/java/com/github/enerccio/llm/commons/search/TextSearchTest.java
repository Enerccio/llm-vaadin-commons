package com.github.enerccio.llm.commons.search;

import com.github.enerccio.llm.commons.domain.service.search.replace.TextHit;
import com.github.enerccio.llm.commons.domain.service.search.replace.TextSearch;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The search and replace of a text ({@link TextSearch}): literal and regular expression, the case, the hits. */
class TextSearchTest {

    @Test
    void aLiteralTextIsCaseSensitiveUnlessAsked() {
        assertThat(TextSearch.of("Sea", "Ocean", false).apply("Sea and sea").newText()).isEqualTo("Ocean and sea");
        assertThat(TextSearch.of("Sea", "Ocean", false, false).apply("Sea and sea").newText()).isEqualTo("Ocean and Ocean");
        assertThat(TextSearch.of("a.b", "x", false).apply("a.b axb").newText()).as("no pattern characters").isEqualTo("x axb");
    }

    @Test
    void aRegularExpressionReplacesWithItsGroups() {
        TextSearch search = TextSearch.of("(\\w+)@(\\w+)", "$2 at $1 \\$", true);

        assertThat(search.apply("mail bob@home now").newText()).isEqualTo("mail home at bob $ now");
        assertThat(TextSearch.of("(?i)sea", "-", true).apply("SEA sea").newText()).isEqualTo("- -");
    }

    @Test
    void theHitsCarryTheFieldAndTheTextAround() {
        TextSearch.Result result = TextSearch.of("pier", "dock", false).apply("text", "She waited on the pier at dusk.");

        assertThat(result.found()).isTrue();
        assertThat(result.hits()).hasSize(1);
        TextHit hit = result.hits().getFirst();
        assertThat(hit.field()).isEqualTo("text");
        assertThat(hit.match()).isEqualTo("pier");
        assertThat(hit.before()).endsWith("on the ");
        assertThat(hit.after()).startsWith(" at dusk");
        assertThat(hit.replacement()).isEqualTo("dock");
    }

    @Test
    void emptyMatchesAreIgnored() {
        TextSearch search = TextSearch.of("a*", "x", true);

        assertThat(search.matches("bbb")).isFalse();
        assertThat(search.apply("baab").newText()).isEqualTo("bxb");
        assertThat(search.apply("").found()).isFalse();
        assertThat(search.apply(null).newText()).isNull();
    }

    @Test
    void invalidSearchesAreRefused() {
        assertThatThrownBy(() -> TextSearch.of("", "x", false)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TextSearch.of("(open", "x", true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TextSearch.of("(a)", "$2", true)).as("a group that does not exist")
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theLiteralForTheDatabaseOnlyWhenItNarrowsCorrectly() {
        assertThat(TextSearch.of("Sea", "", false).literal()).isEqualTo("Sea");
        assertThat(TextSearch.of("sea", "", false, false).literal()).isEqualTo("sea");
        assertThat(TextSearch.of("Čaj", "", false, false).literal()).as("the database folds only A-Z").isNull();
        assertThat(TextSearch.of("Čaj", "", false, true).literal()).isEqualTo("Čaj");
        assertThat(TextSearch.of("s.a", "", true).literal()).isNull();
    }
}
