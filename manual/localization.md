---
label: Localization
icon: globe
order: 520
covers:
  - src/main/java/com/github/enerccio/llm/commons/loc
  - src/main/java/com/github/enerccio/llm/commons/extensions/ExtensionHasLocalization.java
  - src/main/java/com/github/enerccio/llm/commons/extensions/PluginLocalizationBundle.java
  - src/main/java/com/github/enerccio/llm/commons/ui/widgets/LanguageSelector.java
  - src/main/java/com/github/enerccio/llm/commons/ui/PageLanguage.java
  - src/main/java/com/github/enerccio/llm/commons/ui/PageLanguageInitListener.java
verified: 728e05c
---

# Localization

Every text of the UI is a key of an enum of keys, a `LocalizationKey`, looked up in the language of the session. The
library's keys are **`L`** (`loc/L.java`), with texts in ten languages: the `LocalizationBundle*` classes for English
(`EN`, the default, complete), Japanese, French, Spanish, German, Korean, Italian, Czech and Slovak (plus Chinese from the extension `chinese-localization` of llm-vaadin-commons-extensions).
A `LocalizationBundle` also gives the language's formats (dates, numbers).

```java
@Autowired
private Localization loc;

new Button(loc.getValue(L.LABEL_CLOSE));
```

The language is the session's (`SessionPoint`, set from the user's setting when the page opens, changed by
`LanguageSelector`); without a session it is the default. Before a login the session has none: `LoginCheckRoute.showLogin`
gives it the first language of the browser's `Accept-Language` that has a bundle (`PageLanguage.applyBrowserLanguage`,
`Localization.resolveBrowserLanguage` / `applyBrowserLanguage`), so the login page speaks it; the application keeps it
after the login for a user who has chosen no language. A text that does not belong to the session, a word written into
an exported book, takes the language explicitly: `loc.getValue(language, key)`. The session scoped bean is read only in a request (or a
thread with its attributes, `ThreadCopyRequestAttributes`); what a request reads is kept in the Vaadin session as well, so
the UI's work outside a request, a `ui.access` from a worker or the cells of a grid sent with a push, is in the session's
language too. **Never keep a looked-up text** beyond the page or request.

The page carries the language too: `PageLanguage` sets `<html lang>` (screen readers, the browser's spell check, CSS
hyphenation) and the UI's `Locale` (Vaadin's date pickers and number formats). `PageLanguageInitListener`, which Vaadin
finds through `META-INF/services`, applies it to every UI after each navigation, and `LoginCheckRoute` applies it after
the login has set the user's language; a switch of `LanguageSelector` reloads the page. An application needs no code of
its own for it.

## The application's own texts

An application adds **its own enum of keys** and registers its bundles (`TextBundle`s, filled with `setValue` in a
`TextBundleBase`) with `Localization.registerTexts`; `getValue` takes keys of any enum. A field that holds keys of
several enums is a `LocalizationKey`. An annotation element holds one enum type, so the texts of commands and template
variables have one text annotation per enum ([Commands](commands.md#texts), [Templates](templates.md#template-data)).

Keys name the English text, not the screen: reuse a key (`LABEL_CLOSE`) before adding a per-screen duplicate. The
files are grouped by prefix (`LABEL_`, `ENUM_`, `ERROR_`, `MSG_`, `HELP_`, `DESC_`) under `// --- PREFIX ---` headers;
add a key at the end of its group, in the enum and in **every** bundle. The library's `BundleCompletenessTest` checks
that each bundle of `L` has every key.

## Changing the library's texts

An application that wants other words for some of the library's texts does not subclass the bundles: it declares a
`LocalizationOverride` bean.

```xml
<bean class="com.github.enerccio.llm.commons.loc.LocalizationOverride">
    <property name="texts">
        <map>
            <entry key="*"><map><entry key="L.LABEL_SAVE_LOGIN" value="Keep me signed in" /></map></entry>
            <entry key="de"><map><entry key="L.LABEL_SAVE_LOGIN" value="Angemeldet bleiben" /></map></entry>
        </map>
    </property>
    <property name="replacements">
        <map>
            <entry key="*"><map><entry key="this application" value="Example" /></map></entry>
        </map>
    </property>
</bean>
```

- **texts**: per language (or `*` for all) a map of key (`L.LABEL_CLOSE`, or the constant alone for `L`) to text. The
  language's text wins, then the one for all languages, then the bundle.
- **replacements**: per language (or `*`), text to replace in every text of that language; the library's texts say
  *this application* where an application would say its name.
- **transformers**: code that changes any text last.

A language added later (by a plugin) is covered by what is given for `*`.

## Languages from plugins

An extension that implements `ExtensionHasLocalization` brings languages: `getLocalizationBundles()` (the `L` texts and
the formats) and `getTextBundles()` (the texts of the application's enums), registered when it is loaded and removed
when it is unloaded. A bundle for a language that has one already is refused.

## Texts of a plugin's own UI

A plugin can't add keys to an enum. Its texts are the English sentences themselves, `public static final String`
constants of its `PluginLocalizationBundle` subclass, translated in `loadKeys()`:

```java
public class MyLocalization extends PluginLocalizationBundle {
    public static final String EXPORT_INSTRUCTIONS = "Export instructions";

    @Override
    protected void loadKeys() {
        ja(EXPORT_INSTRUCTIONS, "指示をエクスポート");
        de(EXPORT_INSTRUCTIONS, "Anweisungen exportieren");
        // zh, fr, es, ko, it, cs, sk
    }
}

button.setText(T.localized(EXPORT_INSTRUCTIONS));
```

Text with values uses `String.format` placeholders in the key (`localized(FAILED).formatted(reason)`). Built-in prompts
of a plugin follow the user's *prompt* language (`getPromptLanguage()`, `forPromptLanguage`), not the UI's.
