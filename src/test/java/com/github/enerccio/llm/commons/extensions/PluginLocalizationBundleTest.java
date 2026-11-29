package com.github.enerccio.llm.commons.extensions;

import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.loc.Language;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link PluginLocalizationBundle}: a plugin's text in the language of the session, the English text when there is no
 * translation, and the prompts of the prompt language.
 */
class PluginLocalizationBundleTest extends PlatformTestBase {

    static final String EXPORT = "Export";
    static final String UNTRANSLATED = "Only in English";

    static final class Texts extends PluginLocalizationBundle {
        @Override
        protected void loadKeys() {
            ja(EXPORT, "エクスポート");
            de(EXPORT, "Exportieren");
        }

        String prompt() {
            return forPromptLanguage("Write.", Map.of(JA, "書いて。"));
        }
    }

    @Autowired
    private SessionPoint sessionPoint;

    @AfterEach
    void english() {
        sessionPoint.setLanguage(Language.EN);
    }

    @Test
    void theTextFollowsTheLanguageOfTheSession() throws Exception {
        login();
        Texts texts = new Texts();
        assertThat(texts.localized(EXPORT)).isEqualTo(EXPORT);

        sessionPoint.setLanguage(PluginLocalizationBundle.JA);
        assertThat(texts.localized(EXPORT)).isEqualTo("エクスポート");
        assertThat(texts.localized(UNTRANSLATED)).as("no translation").isEqualTo(UNTRANSLATED);

        sessionPoint.setLanguage(PluginLocalizationBundle.FR);
        assertThat(texts.localized(EXPORT)).as("a language without translations of the plugin").isEqualTo(EXPORT);
    }

    @Test
    void thePromptsFollowThePromptLanguage() throws Exception {
        login();
        Texts texts = new Texts();

        assertThat(texts.getPromptLanguage()).isEqualTo(Language.EN);
        assertThat(texts.prompt()).isEqualTo("Write.");
    }
}
