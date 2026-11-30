---
label: Building and contributing
icon: tools
order: 200
covers:
  - pom.xml
  - retype.yml
  - tools
  - .github/workflows
verified: d5d5269
---

# Building and contributing

Java 25 and Maven 3.9. The build weaves the classes (AspectJ for `@Configurable`, `BuildTimeWeaver` for
`@Extendable` in `process-classes`), so build with Maven or an IDE set to the Ajc compiler; plain `javac` compiles but
every injected field is `null` at run time.

```sh
mvn install -DskipTests       # the JAR and the test-jar into ~/.m2, which the applications build against
mvn clean test                # the tests, on the library alone
mvn clean test -Dtest=BuildInfoTest
mvn clean test -Dbuild.dir=/tmp/llmc-build   # build elsewhere than target/ (classes in /tmp/llmc-build-platform)
```

Always run the tests with `clean`: after a `package` or `install`, an incremental compile can leave classes unwoven.

As the submodule of an application (a `platform` folder in its repository), a change of the library is a commit and a push
here first, then the new pointer in the application.

## Rules a change keeps

- **No application's name** in a class, text, comment, setting or stored name. What an application shows or stores
  comes from `BuildInfo` ([Configuration](configuration.md)).
- **Stored names are compatible**: renaming a setting, cookie, storage key or table breaks the installations of the
  applications; it is a major version and a CHANGELOG entry.
- **The public API of `@Extendable` classes** is declared with `@PublicAPI`; `from` is this library's version
  ([Extendable hooks](extensions/extendable.md#the-public-api)). `PublicAPISignatureTest` fails when an annotation is
  missing or differs from the compiled class and prints the one to paste.
- **Localization**: a new key of `L` goes at the end of its prefix group, in the enum and in every bundle;
  `BundleCompletenessTest` checks the bundles.
- Record every change an application or a plugin can notice in `CHANGELOG.md` under `[Unreleased]`.

## The documentation

This site has two parts: the manual (Retype, sources in `manual/`) and the Javadoc. Both are built into `docs/` (ignored
by git, never committed) by:

```sh
tools/docs_build.sh               # Retype into docs/, then mvn javadoc:javadoc copied to docs/javadoc
tools/docs_build.sh --no-javadoc  # the manual only
retype start                      # the manual with live reload
```

The **Docs** workflow (`.github/workflows/docs.yml`) runs the same script and publishes `docs/` to GitHub Pages when a
change reaches `master` (Settings → Pages → Source: GitHub Actions). Retype's version is pinned there; raise it
together with the local one (`retype --version`).

### Keeping the pages true

Each page names in its front matter the code it describes (`covers`, paths relative to the repository root) and the
commit it was last checked against (`verified`). After a code change:

```sh
python3 tools/check_dev_docs.py       # pages whose covered code changed since their verified commit
python3 tools/check_dev_docs.py -v    # ... and the files that changed
```

Update the pages it flags. Once a page matches the code, stamp it in a commit of its own (the stamp names a commit that
already exists):

```sh
python3 tools/check_dev_docs.py --stamp models.md extensions/index.md   # names relative to manual/
```

A new class gets a Javadoc comment that says what it is for; the Javadoc is the reference of the details, the manual
says how the parts fit together.
