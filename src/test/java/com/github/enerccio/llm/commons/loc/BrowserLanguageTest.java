package com.github.enerccio.llm.commons.loc;

import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Before a login the page speaks the browser's language: the first of its languages that has a bundle.
 */
class BrowserLanguageTest extends PlatformUITestBase {

    @Autowired
    private SessionPoint sessionPoint;

    @Autowired
    private Localization loc;

    @Test
    void theFirstLanguageOfTheBrowserWithABundleIsChosen() {
        assertThat(loc.resolveBrowserLanguage(List.of(Locale.forLanguageTag("de-AT"), Locale.ENGLISH)))
                .isEqualTo(Language.of("de"));
        assertThat(loc.resolveBrowserLanguage(List.of(Locale.forLanguageTag("xx-YY"), Locale.forLanguageTag("ja-JP"))))
                .as("a language without a bundle is skipped").isEqualTo(Language.of("ja"));
        assertThat(loc.resolveBrowserLanguage(List.of(Locale.forLanguageTag("xx")))).isNull();
        assertThat(loc.resolveBrowserLanguage(List.of())).isNull();
        assertThat(loc.resolveBrowserLanguage(null)).isNull();
    }

    @Test
    void aSessionWithoutALanguageTakesTheBrowsers() {
        sessionPoint.setLanguage(null);
        assertThat(loc.applyBrowserLanguage(List.of(Locale.FRANCE))).isEqualTo(Language.of("fr"));
        assertThat(sessionPoint.getLanguage()).isEqualTo(Language.of("fr"));
    }

    @Test
    void aSessionWithALanguageKeepsIt() {
        sessionPoint.setLanguage(Language.of("ja"));
        assertThat(loc.applyBrowserLanguage(List.of(Locale.FRANCE))).isEqualTo(Language.of("ja"));
        assertThat(sessionPoint.getLanguage()).isEqualTo(Language.of("ja"));
    }

    @Test
    void aBrowserWithoutAKnownLanguageLeavesTheDefault() {
        sessionPoint.setLanguage(null);
        assertThat(loc.applyBrowserLanguage(List.of(Locale.forLanguageTag("xx")))).isEqualTo(loc.getDefaultLanguage());
        assertThat(sessionPoint.getLanguage()).isNull();
    }
}
