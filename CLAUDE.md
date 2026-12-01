# CLAUDE.md

LLM Vaadin Commons: the platform library under Marginalia (and Joi). Java 25, Vaadin Flow, Spring XML without Spring
Boot, Hibernate + SQLite + Flyway, OSGi (Felix) extensions. Packages `com.github.enerccio.llm.commons.*`, artifact
`io.github.enerccio:llm-vaadin-commons`, own version (CHANGELOG.md), no parent POM.

## Rules

- **Never name an application.** No class, text, comment, setting or stored name says Marginalia (or Joi). What an
  application shows or stores comes from `BuildInfo` (`application-name`, `application-id`, `application-manual`);
  stored names use `BuildInfo.current().getId()` / `setting(name)`, API keys start with
  `application-api-key-prefix` (default the id), runtime-only names (JS globals, DOM events, CSS
  names) the prefix `llmc`. A text a page needs that names the application is supplied by the application's subclass
  (`LoginCheckRoute.getAppAdditionalInformation()`, `JobsView`).
- **Compatibility:** applications keep their stored names when they move to a new version; renaming a setting,
  cookie, storage key or table is a breaking change (CHANGELOG, major version).
- **`@PublicAPI(from = ...)`** on every instrumented method of an `@Extendable` class: `from` is this library's
  version that made the change visible. `PublicAPISignatureTest` (here, on the library's classes; the logic is
  `PublicAPISignatureContract` in the test-jar, which each application runs on its own classes with its own version)
  fails when an annotation is missing or differs from the compiled class and prints the one to paste. When you add,
  rename, retype or remove an instrumented method, an argument, a named object local, the return type or a declared
  field, run `mvn clean test -Dtest=PublicAPISignatureTest`, update the annotation with `from` = this version, and
  check the applications and plugins that use it. Never edit an annotation only to silence the test.
- Weaving: `@Configurable` via AspectJ compile-time weaving, `@Extendable` via `BuildTimeWeaver` in `process-classes`.
  Keep `-parameters` and `preserveAllLocals`. Always run tests with `clean`.
- Localization: the keys are `L` (`loc/L.java`), the texts the `LocalizationBundle*` classes (EN complete; JP, FR, ES,
  DE, KO, IT, CZ, SK checked by `BundleCompletenessTest` to have every key, with the placeholders of the English text; Chinese
  is `LocalizationBundleZH` of the extension `chinese-localization` in llm-vaadin-commons-extensions). Add a key at the
  end of its prefix group in the enum and every bundle (the Chinese one too); reuse a key with the same English text
  first.
- Styles: `src/main/resources/META-INF/frontend/styles/platform-styles.css` with the constants in `CssStyles`.
- Schema: the library has no migrations of its own; applications own the schema. The test schema is
  `src/test/resources/platform-test-migration/V1__platform.sql` and must match the applications' tables.
- **Docs follow the code.** The developer documentation is `manual/` (Retype) plus the Javadoc. When you change
  behavior or API, update the pages that describe it and the Javadoc of the class. Every page's front matter has
  `covers` (paths relative to this repository) and `verified` (the commit it was last checked against): after a code
  change run `python3 tools/check_dev_docs.py` (`-v` names the changed files) and update the flagged pages; once a page
  matches the code, stamp it with `python3 tools/check_dev_docs.py --stamp <page>.md` (relative to `manual/`) in a commit of its own
  (the stamp is a commit that already exists). A new page gets `covers`. A new public class gets a Javadoc comment.
- `docs/` is the generated site: ignored by git, never edited or committed. The Docs workflow
  (`.github/workflows/docs.yml`) builds and publishes it to GitHub Pages on `master`.
- `CHANGELOG.md`: every change an application or plugin can notice goes under `[Unreleased]` (Added / Changed / Fixed).
- `protocol/` is a second Maven project (`llm-vaadin-commons-protocol`, same version, plain Java and Gson): the wire
  format of the login of clients, which client programs use without the platform. The platform depends on it, so
  `mvn install -f protocol/pom.xml` comes first (applications list `platform/protocol` as a module before `platform`).
  Its JSON Schemas are the source of truth; `AuthSchemaContractTest` checks the records against them.

## Commands

```sh
mvn install -DskipTests      # JAR and test-jar into ~/.m2 (applications build against it)
mvn clean test               # the tests, on the library alone (its test Spring XML)
mvn clean test -Dtest=BuildInfoTest
mvn clean test -Dtest='PublicAPISignatureTest,BundleCompletenessTest'
tools/docs_build.sh                 # manual (retype 4.6.0) into docs/ and the Javadoc into docs/javadoc
tools/docs_build.sh --no-javadoc    # the manual only; `retype start` for live reload
python3 tools/check_dev_docs.py -v  # pages whose covered code changed since their verified commit
```

`java tools/ClaudeProxy.java` is an OpenAI-compatible server over the `claude` command line tool, for dev runs of an
application on Claude (see `manual/models.md#claude-in-development`); JDK only, never part of the library's JAR.

The tests boot `src/test/resources/META-INF/spring/test-application-config.xml` on SQLite in `target/test-home`, with
`PlatformTestBase` and `MockLLMServer` (no network). The test-jar carries them for the applications' tests.
