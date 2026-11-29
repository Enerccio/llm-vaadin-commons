# CLAUDE.md

LLM Vaadin Commons: the platform library under Marginalia (and Joi). Java 25, Vaadin Flow, Spring XML without Spring
Boot, Hibernate + SQLite + Flyway, OSGi (Felix) extensions. Packages `com.github.enerccio.llm.commons.*`, artifact
`io.github.enerccio:llm-vaadin-commons`, own version (CHANGELOG.md), no parent POM.

## Rules

- **Never name an application.** No class, text, comment, setting or stored name says Marginalia (or Joi). What an
  application shows or stores comes from `BuildInfo` (`application-name`, `application-id`, `application-manual`);
  stored names use `BuildInfo.current().getId()` / `setting(name)`, runtime-only names (JS globals, DOM events, CSS
  names) the prefix `llmc`. A text a page needs that names the application is supplied by the application's subclass
  (`LoginCheckRoute.getAppAdditionalInformation()`, `JobsView`).
- **Compatibility:** applications keep their stored names when they move to a new version; renaming a setting,
  cookie, storage key or table is a breaking change (CHANGELOG, major version).
- **`@PublicAPI(from = ...)`** on every instrumented method of an `@Extendable` class: `from` is this library's
  version that made the change visible. `PublicAPISignatureTest` (in the applications) checks the annotations.
- Weaving: `@Configurable` via AspectJ compile-time weaving, `@Extendable` via `BuildTimeWeaver` in `process-classes`.
  Keep `-parameters` and `preserveAllLocals`. Always run tests with `clean`.
- Localization: the keys are `L` (`loc/L.java`), the texts the `LocalizationBundle*` classes (EN complete; JP, FR, ES,
  DE, KO, IT checked to have every key). Add a key at the end of its prefix group in the enum and every bundle.
- Styles: `src/main/resources/META-INF/frontend/styles/platform-styles.css` with the constants in `CssStyles`.
- Schema: the library has no migrations of its own; applications own the schema. The test schema is
  `src/test/resources/platform-test-migration/V1__platform.sql` and must match the applications' tables.

## Commands

```sh
mvn install -DskipTests      # JAR and test-jar into ~/.m2 (applications build against it)
mvn clean test               # the tests, on the library alone (its test Spring XML)
mvn clean test -Dtest=BuildInfoTest
```

The tests boot `src/test/resources/META-INF/spring/test-application-config.xml` on SQLite in `target/test-home`, with
`PlatformTestBase` and `MockLLMServer` (no network). The test-jar carries them for the applications' tests.
