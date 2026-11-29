# Changelog

All notable changes to this library are documented in this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the library follows
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- `MenuRegistry<K, H, T, I>` (`ui.menu`): the items of the menus of an editor that an application and its extensions fill,
  for any enum of menus `K`, host `H` and target `T`, with plain string keys; `MenuItemDefinition` (the application's item
  class extends it), `MenuDefinition`, `MenuNode` and `BuiltMenu` build them into Vaadin menus. Groups, positions, owners
  (`ExtensionRegistrations`) and the key bindings of the items are the registry's.
- `LoginRules` (`domain.security`): what a login may be (`isValid`, `check`, `sameName`); the text `L.MSG_LOGIN_NOT_ALLOWED`.
- `UserRepository.findStoredLogin(id)` and `findLogins()`.

### Changed

- **Breaking:** `MenuKind` and `StoryMenuKeys` are gone: the kinds of menus are the application's enum (`MenuGroup<K>` is
  generic), the keys of its items the application's constants.
- The Javadoc, the comments and the developer manual name no application: the examples use neutral names (an item,
  a document) and the links to an application's classes are gone. No code, text or stored name changed.

### Fixed

- A login is the name of the user's data folder and was not checked: one with `..` or a path separator put the folder
  (uploads, backups) outside the data folder or onto the folder of another user, and two logins that differ only in
  case shared a folder on macOS and Windows. `UserService.save` now refuses such a login for a new user and for a
  rename (`IllegalArgumentException`; `IllegalStateException` when another user has it in any case), and
  `isLoginAvailable` ignores the case. Logins that exist are not touched.
- Renaming a user left their files in the folder of the old login. The folder is moved with the login, the other
  sessions of the user are ended, and a rename onto a folder that exists is refused.
- `UserDialog`: a login, name or role changed together with the password was not saved.

## [1.0.0] - 2026-11-29

### Added

- The platform layer of Marginalia 1.9 as a library of its own: packages `com.github.enerccio.llm.commons.*` (were
  `com.github.enerccio.marginalia.*`), artifact `io.github.enerccio:llm-vaadin-commons` (was
  `com.github.enerccio:marginalia-platform`), no parent POM. The history before this version is Marginalia's.
- The application names itself through `BuildInfo` (`application-name`, `application-id`, `application-manual`); the
  id prefixes the settings, cookies, browser storage, backups and the data folder (default `llmc`).
- `Configuration.secretLabel`: the label of the derived secrets, the id by default.
- `application-api-key-prefix` in the build info: the start of the API keys (`ApiKeyService.tokenStart()`, was the
  constant `TOKEN_START = "mrg_"`); the id by default.
- `PublicAPISignatureContract` and `PublicAPISignatures` in the test-jar: an application checks the `@PublicAPI`
  annotations of its own class roots; the library checks its own (`PublicAPISignatureTest`), and its bundles of `L`
  (`BundleCompletenessTest`).
- The HTTP API names no application: `ApiTargets.collection()` / `item()` name the targets in the paths
  (`GET /<collection>`, `POST /<collection>/{<item>}/commands/{name}`; none by default) with the texts of their calls,
  `list(ApiRequest)` replaces `list(boolean all)`, and `folders` left `ApiTargets`. The application and extensions add
  calls with `ApiRoute` (a bean, or `ApiDispatcher.registerRoute`), listed in the OpenAPI description;
  `ApiRequest.flag(name)` reads a true/false query parameter.
- Places in the UI for plugins that name no application class: `UserExtensionContainer` (panels of the user's
  settings, shown by `UserExtensionAccordion`) and `InferenceScopeActions` (buttons next to a run of a kind of
  inference, shown by `InferenceScopeActionBar`), both on `KeyedExtensionRegistry` (an `ExtensionRegistrations`, an
  application adds its own registries on it). The application declares the two beans.
- `PromptViewerDialog` and `PromptDescriptor` (`ui.dialogs`): a read-only dialog of prompts and requests, described by its
  columns and sections, for a history or a single prompt.
- The developer documentation: a Retype manual (`manual/`) and the Javadoc, published to GitHub Pages
  (https://enerccio.github.io/llm-vaadin-commons/) by the Docs workflow, built locally with `tools/docs_build.sh`;
  `tools/check_dev_docs.py` lists the pages whose covered code changed.

### Changed

- `MarginaliaExtension` is `ApplicationExtension`; the browser events, JS globals, custom elements and Handlebars
  data keys use the prefix `llmc` instead of `marginalia`.
- `LoginCheckRoute.getAppAdditionalInformation()` and `JobsView` are abstract; the application supplies its texts.
- No text names an application: `LABEL_USED_OUTSIDE_MARGINALIA` is `LABEL_USED_OUTSIDE_THIS_APPLICATION`,
  `LABEL_APP_DESC` left the library.
- `ProgressBarDialog.endWithoutResult()` and `isEndingWithoutResult()` are public, as are the menu, API and
  extension-log members applications used from the same package.

[Unreleased]: https://github.com/enerccio/llm-vaadin-commons/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/enerccio/llm-vaadin-commons/releases/tag/v1.0.0
