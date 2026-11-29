# LLM Vaadin Commons

A Java library for self-hosted web applications that work with OpenAI-compatible language models, built on
Vaadin Flow, Spring (XML, no Spring Boot), Hibernate, SQLite and Flyway. It is the platform layer of
[Marginalia](https://github.com/enerccio/Marginalia): everything such an application needs that has nothing to do
with its own subject.

- **Entities and services:** base, owned and extendable entities (soft delete, uuids, extended attributes in JSON),
  their services and repositories, cleanup and trash, tags, resources (stored files), settings.
- **Users and security:** login, saved logins, permissions, API keys, an administrator's pages.
- **Models:** AIs and protocols, usage and limits of shared AIs, inference (OpenAI-compatible, streaming, tools,
  structured output), the gate of a model, GPU locks, tokenizers, extension AIs.
- **Templates:** Handlebars prompts with SillyTavern macros.
- **Extensions:** OSGi (Felix) bundles loaded at runtime, `@Extendable` classes whose methods plugins decorate,
  commands, IPC, notifications, jobs.
- **UI:** shared widgets, dialogs, menus, keyboard shortcuts, localization (`L`, eight languages), CSS utilities.
- **Tests:** a test-jar with `PlatformTestBase`, a mock OpenAI-compatible server and CRUD contracts.

Documentation for developers: **https://enerccio.github.io/llm-vaadin-commons/** (the manual and the
[Javadoc](https://enerccio.github.io/llm-vaadin-commons/javadoc/)).

## Using it

```xml
<dependency>
  <groupId>io.github.enerccio</groupId>
  <artifactId>llm-vaadin-commons</artifactId>
  <version>1.0.0</version>
</dependency>
```

It is not published to a repository: add this repository as a git submodule of the application and build it from
source (`mvn install -DskipTests`), or make it a module of the application's reactor.

The application names itself in `META-INF/build-info/build-info.properties`:

```properties
application-name=Example
application-id=example
application-manual=https://example.org/manual/
example-version=${project.version}
example-build-timestamp=${maven.build.timestamp}
```

The id is the prefix of every name the library stores or reads: settings (`example.x` / `EXAMPLE_X`), the data folder
(`~/.example`), cookies, browser storage, database backups. Login pages and the jobs page are abstract: the
application's subclasses supply the texts that name it.

The library ships no Spring XML; `src/test/resources/META-INF/spring/test-application-config.xml` is the example of
the wiring an application writes.

## Building

JDK 25 and Maven 3.9:

```sh
mvn install -DskipTests   # the JAR and the test-jar into ~/.m2
mvn clean test            # the tests (always with clean: AspectJ weaving)
tools/docs_build.sh       # the documentation into docs/ (Retype and the Javadoc)
```

## License

See [LICENSE](LICENSE).
