package com.github.enerccio.llm.commons.loc;

import com.github.enerccio.llm.commons.domain.collections.AIType;
import com.github.enerccio.llm.commons.domain.collections.LimitStrategy;
import com.github.enerccio.llm.commons.domain.collections.ProtocolType;
import com.github.enerccio.llm.commons.domain.collections.ReasoningEffort;
import com.github.enerccio.llm.commons.domain.collections.ReasoningPassthrough;
import com.github.enerccio.llm.commons.domain.collections.ResetStrategy;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;

import java.text.DateFormat;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Texts and formats of the UI in the language of the current session ({@code SessionPoint}), the default language
 * when there is no session (startup, scheduled tasks). The formats and the platform's texts ({@link L}) come from
 * {@link LocalizationBundle}s, one per {@link Language}; every layer above the platform has its own enum of keys
 * ({@link LocalizationKey}) and registers its {@link TextBundle}s with {@link #registerTexts}, so
 * {@link #getValue(LocalizationKey)} gives the texts of all of them.
 * <p>
 * The labels of the application's own enums and the built-in prompts are in the application's subtype,
 * the application's own subtype, which its bean is.
 */
public interface Localization {

    /**
     * The text in the language of the current session; a text its bundle doesn't have is taken from the default
     * language.
     */
    String getValue(LocalizationKey key);

    /**
     * The text in the language, for what is said outside of a session (a message to a webhook): the default language when the
     * language has no bundle or the bundle lacks the text.
     */
    String getValue(Language language, LocalizationKey key);

    /**
     * The key whose text in the language of the session is the text, of any enum; null when there is none.
     */
    LocalizationKey parseValue(String text);
    /** The locale of the current language. */
    Locale getLocale();
    /** The format of a date in the current language. */
    DateFormat getDateFormat();
    /** The format of a time of day in the current language. */
    DateFormat getHourFormat();
    /** The format of a date with the time in the current language. */
    DateFormat getDateHourFormat();
    /** A comparator of texts that orders the numbers in them by value (2 before 10), in the order of the current language. */
    Comparator<String> createNaturalLanguageComparator();
    /** A comparator of texts in the order of the current language. */
    Comparator<String> createLocaleComparator();

    /** The key of the name of the AI type. */
    L getAIType(AIType aiType);
    /** The key of the name of the protocol type. */
    L getProtocolType(ProtocolType t);
    /** The key of the name of the reasoning effort. */
    L getReasoningEffort(ReasoningEffort t);
    /** The key of the name of the reasoning passthrough. */
    L getReasoningPassthrough(ReasoningPassthrough t);
    /** The key of the name of the limit strategy. */
    L getLimitStrategy(LimitStrategy t);
    /** The key of the name of the reset strategy. */
    L getResetStrategy(ResetStrategy t);
    /** The key of the name of the cleanup policy. */
    L getCleanupPolicy(CleanupReference.Policy t);
    /** The key of the name of the permission type. */
    L getPermissionType(PermissionType t);

    /**
     * Localized name of the kind of object an entity class stands for (a model, a user...), subclasses use the name of
     * their closest known superclass.
     */
    String localizeDomainObject(Class<?> clazz);

    /**
     * Language that is used when the session has none, or has one without a bundle.
     */
    Language getDefaultLanguage();

    /**
     * Language of the current session, always one that has a bundle.
     */
    Language getCurrentLanguage();

    /**
     * Languages that have a bundle, sorted by their names.
     */
    List<Language> getAvailableLanguages();

    /**
     * Name of the language in the language itself, the code when it has no bundle.
     */
    String getDisplayName(Language language);

    /**
     * The language with the code when it has a bundle, otherwise the default language.
     */
    Language resolveLanguage(String code);

    /**
     * The first of the languages a browser asks for (its locales, preferred first) that has a bundle, matched by the language
     * of the locale (a {@code de-AT} browser gets German); null when none of them has one.
     */
    Language resolveBrowserLanguage(List<Locale> locales);

    /**
     * Gives a session that has no language yet (before a login) the first of the browser's languages that has a bundle, so
     * the login page speaks it; a session with a language, or a browser with none, is left as it is. The language of the
     * session after it.
     */
    Language applyBrowserLanguage(List<Locale> locales);

    /**
     * The language of the built-in prompts for the current session: the user's setting {@code promptLanguage} (in an
     * agent run the language of the agent), English when it is not set, has no prompts or there is no session. Which
     * languages have prompts is the application's ; the platform alone has only English. Independent
     * of the language of the interface.
     */
    Language getPromptLanguage();

    /**
     * The languages that have built-in prompts, English first.
     */
    List<Language> getPromptLanguages();

    /**
     * The language with the code when it has built-in prompts, otherwise English.
     */
    Language resolvePromptLanguage(String code);

    /**
     * Adds a language.
     *
     * @throws IllegalArgumentException when the language already has a bundle
     */
    void registerBundle(LocalizationBundle bundle);

    /**
     * Removes the bundle if it is the registered one of its language. The default language can't be removed.
     */
    void unregisterBundle(LocalizationBundle bundle);

    /**
     * Adds the texts of an enum of keys other than {@link L} in one language. They are used while the language has a
     * {@link LocalizationBundle}.
     *
     * @throws IllegalArgumentException when the language already has texts of the enum, or the keys are {@link L}
     *                                  (those are a {@link LocalizationBundle}, see {@link #registerBundle})
     */
    void registerTexts(TextBundle<?> texts);

    /**
     * Removes the texts if they are the registered ones of their enum and language. The ones of the default language
     * can't be removed.
     */
    void unregisterTexts(TextBundle<?> texts);
}
