package com.github.enerccio.llm.commons.ui;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link JavascriptLibrary#linkClickEventData}: the prefix is text of the expression, whatever it holds. */
class LinkClickEventDataTest {

    @Test
    void theCharactersOfAnAddressStandAsTheyAre() {
        assertThat(JavascriptLibrary.linkClickEventData("#")).contains("href.indexOf('#') === 0");
        assertThat(JavascriptLibrary.linkClickEventData("/manual/a-b_c.d?x=1&y=%20"))
                .contains("href.indexOf('/manual/a-b_c.d?x=1&y=%20') === 0");
        assertThat(JavascriptLibrary.linkClickEventData("app://item/")).contains("href.indexOf('app://item/') === 0");
    }

    @Test
    void whatCouldEndTheTextIsEscaped() {
        String expression = JavascriptLibrary.linkClickEventData("a'b\\c\nd\re\u2028f\u2029g\"h i<é");
        assertThat(expression).contains("href.indexOf('a\\u0027b\\u005cc\\u000ad\\u000de\\u2028f\\u2029g\\u0022h\\u0020i\\u003c\\u00e9') === 0");
        assertThat(expression).doesNotContain("\n").doesNotContain("\r").doesNotContain("\u2028").doesNotContain("\u2029");
        // one text and nothing after it: as many quotes as with a plain prefix
        assertThat(expression.chars().filter(c -> c == '\'').count())
                .isEqualTo(JavascriptLibrary.linkClickEventData("#").chars().filter(c -> c == '\'').count());
    }

    @Test
    void aPrefixIsNeeded() {
        assertThatThrownBy(() -> JavascriptLibrary.linkClickEventData(null)).isInstanceOf(NullPointerException.class);
    }
}
