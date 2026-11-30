package com.github.enerccio.llm.commons.extensions;

import com.github.enerccio.llm.commons.loc.Language;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.HashMap;
import java.util.Map;

/**
 * Texts of a plugin's own user interface. A plugin can't add keys to the {@code L} enum, so its texts are the English
 * sentences themselves, constants of the subclass ({@code String EXPORT_INSTRUCTIONS = "Export instructions"}): the code
 * asks for {@code bundle.localized(EXPORT_INSTRUCTIONS)} and the bundle returns the
 * translation into the language of the current session, the English key when it has none. A subclass fills the
 * translations in {@link #loadKeys()} with {@link #ja}, {@link #zh}, {@link #fr}, {@link #es}, {@link #de}, {@link #ko}, {@link #it} or {@link #add}; text with values uses
 * {@code String.format} placeholders in the key ({@code localized(FAILED).formatted(reason)}).
 * <p>
 * The built-in prompts of a plugin follow the prompt language of the user ({@code BaseUserSetting.promptLanguage}, see
 * {@link #getPromptLanguage()}), not the language of the interface: the plugin keeps them in an object per language (the
 * English class and a subclass per translation, like the application's {@code Defaults}) and picks one with
 * {@link #forPromptLanguage}.
 */
@Configurable(preConstruction = true)
public abstract class PluginLocalizationBundle {

    public static final Language JA = Language.of("ja");
    public static final Language ZH = Language.of("zh");
    public static final Language FR = Language.of("fr");
    public static final Language ES = Language.of("es");
    public static final Language DE = Language.of("de");
    public static final Language IT = Language.of("it");
    public static final Language KO = Language.of("ko");
    public static final Language CS = Language.of("cs");
    public static final Language SK = Language.of("sk");

    @Autowired
    private Localization loc;

    protected Map<Language, Map<String, String>> keys = new HashMap<>();

    /** A bundle with the translations of {@link #loadKeys()}. */
    public PluginLocalizationBundle() {
        loadKeys();
    }

    /** Adds the translations with {@link #ja}, {@link #zh}, {@link #fr}... (the English text is the key). */
    protected abstract void loadKeys();

    /** Adds the translation of the English text into the language. */
    protected void add(Language language, String message, String translation) {
        keys.computeIfAbsent(language, l -> new HashMap<>()).put(message, translation);
    }

    /** Adds the Japanese translation of the English text. */
    protected void ja(String message, String translation) {
        add(JA, message, translation);
    }

    /** Adds the Chinese translation of the English text. */
    protected void zh(String message, String translation) {
        add(ZH, message, translation);
    }

    /** Adds the French translation of the English text. */
    protected void fr(String message, String translation) {
        add(FR, message, translation);
    }

    /** Adds the Spanish translation of the English text. */
    protected void es(String message, String translation) {
        add(ES, message, translation);
    }

    /** Adds the German translation of the English text. */
    protected void de(String message, String translation) {
        add(DE, message, translation);
    }

    /** Adds the Korean translation of the English text. */
    protected void ko(String message, String translation) {
        add(KO, message, translation);
    }

    /** Adds the Italian translation of the English text. */
    protected void it(String message, String translation) {
        add(IT, message, translation);
    }

    /** Adds the Czech translation of the English text. */
    protected void cs(String message, String translation) {
        add(CS, message, translation);
    }

    /** Adds the Slovak translation of the English text. */
    protected void sk(String message, String translation) {
        add(SK, message, translation);
    }

    /**
     * The language of the built-in prompts of the current session, English when there is none (see
     * {@code Localization.getPromptLanguage()}).
     */
    public Language getPromptLanguage() {
        return loc == null ? Language.EN : loc.getPromptLanguage();
    }

    /**
     * The one of the objects that holds the prompts in the prompt language of the session: {@code english} unless
     * {@code translations} has one for that language.
     */
    protected <D> D forPromptLanguage(D english, Map<Language, D> translations) {
        D translated = translations.get(getPromptLanguage());
        return translated != null ? translated : english;
    }

    /** The text in the language of the session, the English text when there is no translation. */
    public String localized(String message) {
        Language language = loc == null ? null : loc.getCurrentLanguage();
        if (language == null || !keys.containsKey(language)) {
            return message;
        }
        Map<String, String> values = keys.get(language);
        if (!values.containsKey(message))
            return message;
        return values.get(message);
    }

}
