# Changelog

All notable changes to this library are documented in this file. The format is based on
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the library follows
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- **A reasoning token budget for an AI.** `AI.isReasoningBudgetEnabled` and `getReasoningTokenBudget` (extended attributes, **no
  migration**), a check box and a field in the `AIDialog`, which refuses a budget that is not lower than the response tokens.
  `TokenLimits.reasoningTokens(ai, protocol)` is what applies to a request (0: no limit). An OpenAI-compatible AI sends it as
  `thinking_budget_tokens` and `thinking_token_budget`, to OpenRouter as `reasoning.max_tokens`; an extension's provider says that it
  takes one with `ExtensionAIFactory.supportsReasoningBudget()` (default false: the dialog hides it). Six new keys in every bundle.
- **Replacing a model everywhere.** `ReplaceModelDialog` (`ui.dialogs`) takes the model to replace, the new one and a checkbox per area;
  `ModelReplacementService` does it in one transaction and refuses a model in use (`ModelInUseException`). An area is a `ModelScope` bean:
  the library has the one of the extensions (`ExtensionModelScope`), an application adds its own. An extension that stores a model
  registers a `ModelReplacers.Replacer` and gets a `ModelReplacement` (the old and the new model, `replaceIn(json, fields)`). An application
  declares the beans `ModelReplacers`, `ExtensionModelScope` and `ModelReplacementServiceImpl`. `Runs.Run.asksModel` and `isUsingModel`: the
  models a run works with. New keys `LABEL_REPLACE` ... `HELP_REPLACE_MODEL_EXTENSIONS` (11) in every bundle.
- **External files of resources, in storage locations.** An administrator opens folders outside the data folder (a mounted disk) to
  chosen users: `StorageLocationService` (bean `StorageLocationServiceImpl`), with `StorageLocationsPanel` and `StorageLocationDialog` for
  the Admin page. In a *managed* location the application stores files (`store`, from a stream, a folder per user), and
  `ResourceGarbageService` / `ResourceGarbagePanel` delete those no resource uses (`managedLocations()`, `listFiles(ManagedLocation)`); the
  files of a *linked* one are only listed and referenced (`listFiles`, `attach`). `Resource.isExternal()` marks such a resource, its path is
  `<id of the location>/<path in it>`; paths are resolved inside the location (no `..`, no link out of it), and a file is unavailable, never
  an error, when its location is gone, not mounted, or not the owner's to use. The flag and the locations (`AppSettings.storageLocations`)
  are extended attributes: **no migration**. An application that offers it declares the bean in its Spring XML and shows the panel; without
  the bean external files are unavailable and nothing else changes. Keys `LABEL_STORAGE_LOCATIONS` ... `HELP_STORAGE_MODE` (23) in every
  bundle.
- **`ResourceStreamHandler`** (`ui.widgets`): streams the file of a resource from the disk and answers HTTP range requests, so a browser can
  seek in a big video; the right is checked at every request (`ResourceService.findForReader`). `ByteRange` (`utils`) reads the header.
- **A new text file in the `WorkspaceBrowser`.** The button **New text file** (icon on a phone) opens `NewTextFileDialog`
  (`ui.dialogs`), a name (folders in it are made) and a content; the file goes into the open folder within the rules and
  limits of the workspace, nothing is replaced, and a refusal is shown in the dialog, which keeps what was typed.
  `VirtualFileSystem.createText(file, text)` writes a text file only where nothing is yet. Keys `LABEL_NEW_TEXT_FILE`,
  `LABEL_FILE_NAME`, `LABEL_CONTENT`, `MSG_NEW_TEXT_FILE_HINT`, `MSG_FILE_EXISTS` in every bundle.
- **`ui.navigation.PageHistory`: the browser's Back and Forward inside a page of one route.** The page implements
  `PageHistory.View` (where it is as the parameters of its address, going there, asking before it leaves), starts it with
  `PageHistory.of(ui).start(view, root)` and says when the user went somewhere (`PageHistory.changed(Change.OPEN)`, `BACK`,
  `REPLACE`). Every open modal dialog is a step too, with nothing to do for it: Back closes it as Esc would, one that Esc does
  not close stays. A page opened with an address shows its place.
- **Command bundles.** `CommandBundleService` (bean `CommandBundleServiceImpl`) and `CommandBundle`: named sets of commands for
  kinds of agents. The application registers its bundles with their default members; an extension can add its own defaults
  (`addDefaults` / `removeDefaults`, kept by the bundle's id, registered or not); the administrator's choices per command (`setChoice`) win over the defaults and are kept in
  the new extended attribute `AppSettings.commandBundles`. An application that uses it declares the bean in its Spring XML.
- **Clear ended runs.** The collapsed `RunCorner` has a button that dismisses every ended run of the user at once.
- **`JavascriptLibrary.keepClearOf` keeps clear of several elements**: its selector may match more than one.
- **Copying a picture.** `JavascriptLibrary.copyImageToClipboard(element, done)` copies the picture of an `img` element to the clipboard as a PNG.

- **`PermissionType.WEB_SEARCH`: looking things up on the web.** An application whose language models can search the web
  and read pages offers those tools only to users an administrator gave it (`L.ENUM_PERMISSION_WEB_SEARCH`, in every
  language).
- **`JavascriptLibrary.enterMovesToNextRow(element, rowSelector, fieldSelector)`: Enter moves to the next row's field in
  the browser.** A form laid out in rows (a label's values) is typed through with Enter: the focus moves without a round
  trip to the server, so what is typed right after Enter lands in the next field, whose text is selected.
- **`VaadinSessionScope`: session beans in `ui.access` tasks that a worker thread runs.** Vaadin runs the queued tasks of
  a session on the thread that unlocks it, a worker with no request, where the session beans (`user`, `sessionPoint`)
  could not resolve ("Scope 'session' is not active"). Declared as a bean in the application's Spring XML, it replaces
  the `session` scope: without a request context, or with one of another browser session (the request of another user
  that runs the task), the beans are those of the HTTP session of the Vaadin session the thread holds. An application must add `<bean class="com.github.enerccio.llm.commons.bound.VaadinSessionScope" />`.
- **`UIUpdateThrottle`: streamed text shown at most every 120 ms.** `update(key, change)` from the worker for every
  piece, the page runs only the latest change of each key through `ui.access` and a push; `flush()` at the end of the
  stream runs what waits first, `cancel()` drops it. Every run reaches its page on a virtual thread of its own (the
  timer only says when); an update that throws stops neither the updates after it nor the push, and is thrown on after
  them.
- **Files of any kind in an agent's workspace, and documents read as text.** `VirtualFileSystem.writeFile(file, source,
  maxBytes)` copies a file of the disk in, its bytes as they are (a PDF, a download), streamed and counted against the
  total and the number of files; `open(file)` reads a file of any size as a stream. `withDocuments(DocumentReader)` gives a
  view whose `readText` reads the documents the reader takes (a PDF) as their text, so `read_file`, `grep_files` and
  `merge_files` read and search them; `isDocument(file)`. The replace functions never change a document (one alone is
  refused, one below a folder skipped), and nothing is appended to one. `VirtualMount.copyIn` and `open` (default: refused).
- **Webhooks.** A user's addresses that the application tells about its events, signed JSON sent after the commit by
  background threads (a user's deliveries in order, different users' at the same time; an attempt ends within
  `WebhookSender.attemptTimeout`, 20 s) and tried again (1, 5, 30, 120, 720 minutes), with the settings' tab `WebhooksView`. The application
  lists its events with a `WebhookEventSource` bean (`WebhookEventType`: code, label, an hour for an event made once a day)
  and makes them with `WebhookService.publish`; `Webhook`, `WebhookDelivery` (tables `webhooks`, `webhook_deliveries`:
  test schema `V6__webhooks.sql`, to copy into an application's migration), `WebhookService(Impl)`, `WebhookSender`,
  `WebhookWorker`, `WebhookActor`. Headers `X-<Id>-Event`, `-Delivery`, `-Timestamp`, `-Signature` after the application's
  id. `ApiDispatcher` sets the credential of every API and MCP call as the actor of the events it causes. Keys
  `LABEL_WEBHOOKS` ... `MSG_WEBHOOK_HOURS_HINT` (28) in every bundle. Moved here from an application. The address of a webhook is looked up
  before the transaction that saves it (`WebhookSender.checkPublicAddress`, `setAddressGuard`); a test is sent once, by
  the one who queued it (`WebhookService.TEST_WAIT_SECONDS`); an attempt cut off by an interrupt is not counted
  (`Answer.INTERRUPTED`); `WebhookService.findDue(now, max, withoutOwners)`.
- **Hints of run-time template names.** `TemplateContext.extraPropertyHints()` (name → description already in the user's
  language, empty by default): the hints of a template field (`TemplateHints`) list these after `describedProperties()`,
  for names an application takes from its extensions at run time.
- **Pause of a run.** A run made `pausable` can be paused from the panel of the runs (**Pause** / **Resume** next to
  Stop): the step in hand finishes, the next waits at `Run.awaitResume()` until Resume, Stop or a timeout. API:
  `Runs.Builder.pausable(timeout)`, `pausedWith(run)`, `Run.pause()`, `resume()`, `awaitResume()`, `isPaused()`, `isHolding()`.
  A run paused with another goes on when the other is stopped; `Run.stop()` opens the gate also of a run without a stop
  action (a part of a stopped run, once the stop action of the run above has run).
- **`CancellationToken.bind()` / `CancellationToken.current()`:** binds a token to the thread that does the work, for
  the calls that do not take it as an argument. `TokenizerService.countTokens` uses it: with a bound token it waits for
  the model's server on a virtual thread, and a cancel ends the wait at once with the local estimate (and drops the
  connection); once the token is cancelled the server is not asked again. An interrupt of the thread that counts ends
  the count the same way: the thread stays interrupted, the chosen tokenizer stays chosen and no other one is asked.
- **Custom reasoning effort.** `ReasoningEffort.CUSTOM` with the AI's `customReasoningEffort` (an extended attribute,
  `get`/`setCustomReasoningEffort`): the AI dialog shows a text field when it is picked, and an OpenAI-compatible AI sends
  the text as `reasoning_effort` exactly as written (for example `xhigh` or `off`, which some chat templates take instead
  of the four levels), nothing when it is empty. Cloning an AI copies it. Keys `LABEL_CUSTOM_REASONING_EFFORT`,
  `ENUM_REASONING_CUSTOM`, `HELP_CUSTOM_REASONING_EFFORT`. Extension providers that `switch` over `ReasoningEffort`
  meet a new constant.
- **`TabDock`: maximizing a tab.** A double click on a tab of a detachable dock shows that tab alone in the whole dock (the
  other tabs, sheets and the bar of minimized tabs are hidden), another double click brings the dock back as it was (the
  layout, its sizes and selected tabs do not change). Showing another tab (`select`, `restore`), minimizing or closing
  the tab ends it too. API: `maximize(id)`, `unmaximize()`, `getMaximizedId()`; it lasts for the session, not a part of
  the layout or the state.
- **`JavascriptLibrary.forwardPastedImages(element, upload, replace)`:** with `replace` the pasted picture takes the place of
  the file in the upload's list (an upload of one file, `maxFiles` 1, would refuse it otherwise).
- **MCP endpoint:** `POST /api/v1/mcp` (`McpServer`), the Model Context Protocol over Streamable HTTP without sessions
  (JSON-RPC 2.0: `initialize`, `ping`, `tools/list`, `tools/call`; versions 2025-11-25, 2025-06-18, 2025-03-26), with the
  API's keys and scopes. Tools are `McpTool`s from the application's `McpToolProvider` beans, `McpTool` beans, or an
  extension's `ApiDispatcher.registerMcpTool`; `McpTool.route` calls an `ApiRoute`, `McpTool.functions` offers
  `@LLMFunction` methods. An argument that fills a segment of a route's path is one segment (no `/`, `.` or `..`). Listed
  in `ApiDocs.ROUTES`.
- **Authorization code grant with PKCE** for clients that open a browser (MCP clients): `GET /oauth/authorize`,
  `POST /oauth/register` (RFC 7591, public clients whose id carries their registration), `grant_type=authorization_code`
  at `/oauth/token`, the metadata of the API as a protected resource (`/.well-known/oauth-protected-resource`, RFC 9728)
  and `WWW-Authenticate: Bearer resource_metadata=...` on a `401` of the API (`ApiServlet`). New:
  `AuthorizationCodeService` (`AuthorizationCodeServiceImpl`), `AuthorizationDialog` (`openIfAsked` for
  `/?authorize=<request>`), `OAuthEndpoint.withAuthorizationCodes`, `OAuthEndpoint.handle(..., query, ...)` and
  `challenge(base)`. **An application** offers it by declaring the bean `authorizationCodeService` and calling
  `AuthorizationDialog.openIfAsked(location)` after the login. `OAuthServlet.PATHS` has the new well-known paths.
  Protocol 1.1: `AuthProtocol.AUTHORIZE`, `REGISTER`, `PROTECTED_RESOURCE_METADATA`, `AUTHORIZATION_CODE_GRANT`,
  `AUTHORIZATION_PARAMETER`, `authorizationUri`; the records `ProtectedResourceMetadata` and `ClientRegistration`;
  `OAuthMetadata` has `authorization_endpoint`, `registration_endpoint`, `response_types_supported`,
  `code_challenge_methods_supported` and `scopes_supported` (null without the grant; the old constructor stays, but
  clients generated from the schema are regenerated). New texts of `L`: `LABEL_ALLOW_CLIENT`, `MSG_CLIENT_WANTS`,
  `MSG_CLIENT_REQUEST_UNKNOWN`. Another `response_type` or a missing PKCE challenge is answered with an error page
  (400), never a redirect; a redirect URI with a user before its host is refused; when 200 requests wait, the oldest
  gives way to a new one.
- **Password grant of the login of clients:** `POST /oauth/token` with `grant_type=password` (`AuthProtocol.PASSWORD_GRANT`),
  `username`, `password`, `client_id` and `client_name` gives an application's own app the pair of tokens a device gets,
  for users who have no browser at hand to approve a device. Offered while the device login is; throttled and locked
  out as the login page is. `OAuthEndpoint` has a constructor with the `UserService` (the old one offers no password
  grant) and `handle(..., clientAddress)`; `OAuthServlet` passes both.
- **Login of clients** (from an application's own copy, now in the platform): the OAuth device login (RFC 8628) with
  refresh tokens, pairing a device by a QR code, and the token of a client on the server's own machine over a Unix
  socket. `ApiKey` has a kind (`ApiKeyKind`: `KEY`, `OAUTH`, `REFRESH`, `LOCAL`; extended attributes, no migration),
  `ApiKeyService.issueDevice` / `issueLocal` / `refresh` / `findClientsForUser` / `authenticateHeader` and
  `tokenStart(kind)` (`<prefix>_`, `<prefix>a_`, `<prefix>r_`, `<prefix>l_`); `Principal` has the `method`
  (`AuthMethod`) and a null `key` for a call without credentials. New: `DeviceAuthorizationService`,
  `ApiAccessService` with `ApiAccess` (keys, device login, the API for everyone, token lifetimes; Administration →
  API access, `ApiAccessView`), `ApiConfiguration` (no auth, public URL, local socket), `OAuthEndpoint` and
  `OAuthServlet` (`/oauth/*`, `/.well-known/oauth-authorization-server`), `DeviceApprovalDialog` (with
  `openIfAsked` for `/?device=<code>`) and `PairDeviceDialog`; `ApiKeysView` lists the clients and connects devices.
  **An application** declares the beans `apiAccessService` and `deviceAuthorizationService` (and optionally
  `apiConfiguration`), maps `OAuthServlet` and lists the module `protocol` before the platform.
  **No auth lets in only the server's own calls** (`ApiCallOrigin`, `ApiKeyService.authenticateHeader(authorization,
  origin)`, `ApiDispatcher.authenticate(authorization, origin)`): no foreign `Origin` or `Sec-Fetch-Site`, the `Host` a
  loopback name, an IP address or the host of the public URL, so a no-auth server reached under a name sets its public
  URL. A refresh token sent a second time deletes its device (`ApiKey.previousSecretHash`, an extended attribute);
  devices whose refresh token expired are deleted when a new one is connected; when 200 devices wait, the oldest gives
  way to a new one; `PairDeviceDialog` names the device that scanned the code and asks the user to approve or deny it;
  a form with a malformed `%` is a bad request (`OAuthEndpoint.MalformedFormException`).
- **`protocol/`**: the module `io.github.enerccio:llm-vaadin-commons-protocol` (plain Java and Gson), the wire format
  of the login of clients: `AuthProtocol` (paths, grants), the records `DeviceAuthorization`, `TokenResponse`,
  `LocalToken`, `OAuthError`, `OAuthMetadata`, `AuthInfo`, `OAuthEndpoints`, the enum `AuthMethod`, `PairingLink`,
  and their JSON Schemas (`llm-commons-protocol/schemas`). The platform depends on it.
- **Scopes of an application**: `ApiScope` is an interface; the platform's scopes are the enum `PlatformScope` (the
  constants `ApiScope.READ`... stay), an application or an extension registers its own with `ApiScopes.register`;
  `ApiScopes.deviceScopes()` are the scopes of clients. `ApiKey.getScopeNames()`. New texts of `L`:
  `LABEL_PAIR_DEVICE`, `LABEL_CONNECT_DEVICE`, `LABEL_DEVICE_CODE`, `LABEL_APPROVE`, `LABEL_DENY`, `LABEL_DEVICE_SERVER`,
  `LABEL_PAIRING_LINK`, `LABEL_API_KEYS`, `LABEL_ALLOW_DEVICE_LOGIN`, `LABEL_API_FOR_EVERYONE`,
  `LABEL_ACCESS_TOKEN_MINUTES`, `LABEL_REFRESH_TOKEN_DAYS`, `LABEL_FIRST_ADMINISTRATOR`, `ENUM_API_KEY_KIND_KEY`,
  `ENUM_API_KEY_KIND_OAUTH`, `ENUM_API_KEY_KIND_LOCAL`, `MSG_DEVICE_APPROVED`, `MSG_DEVICE_UNKNOWN`,
  `MSG_DEVICE_WANTS`, `MSG_DEVICE_CONNECTED`, `MSG_DEVICE_WAITING`, `MSG_API_KEYS_OFF`, `HELP_DEVICE_CODE`,
  `HELP_PAIR_DEVICE`, `HELP_DEVICE_SERVER`, `HELP_DEVICE_SERVER_LOCAL`, `HELP_API_LOGIN_METHODS`, `HELP_NO_AUTH`;
  the style `CssStyles.PAIR_QR`.
- `tools/ClaudeProxy.java`: images (`image_url` parts with a base64 `data:` URL) are passed to the `claude` tool; a
  `<tool_calls>` block with unbalanced brackets is repaired, and after a round of function results the model is
  reminded of the call format.
- `TabDock.setMinimizedBarVisible` / `isMinimizedBarVisible`: hides the bar of the minimized tabs for an application
  that shows them in its own navigation; tabs still minimize and come back with `restore`.
- `JavascriptLibrary.keepClickInside`: a click on the element (a button inside a tab) does not reach its parents, so
  it does not select the tab.
- Czech and Slovak texts of `L`: `LocalizationBundleCZ` (`cs`) and `LocalizationBundleSK` (`sk`), registered by an
  application like the other bundles; `PluginLocalizationBundle.CS`/`SK` with `cs(...)`/`sk(...)` for plugins.
- `tools/ClaudeProxy.java`: an OpenAI-compatible server over the `claude` command line tool, for running an application
  on Claude in development (flattened history, streaming, structured output, emulated function calls). A `claude` that
  has not ended after `--timeout-minutes` (a fraction is allowed) is stopped; a failure is a 502 with the cause or an
  `error` object in the stream; requests with an `Origin` header (403), a POST that is not `application/json` (415) and
  a body over `--max-body-mb` (413, 64 by default) are refused.
- **Card arbiter of a GPU**: a GPU can take turns with other programs through gpu-control's `/gpu/lease` (a WebSocket;
  the open connection is the lease, one holder at a time, the switch done by gpu-control). `Gpu.arbiterUrl` /
  `arbiterToken` and `GpuLock.cardModels` / `cardContainers` (what the card must hold for the lock, variables allowed);
  the GPU and lock dialogs show them. The arbiter takes the lease on a switch, keeps it between jobs, lets go when
  another program asks (running jobs finish, no new one starts) and when its connection closes. New in
  `domain.service.gpu`: `CardArbiterEndpoint`, `CardNeed`, `CardLeaseClient`, `WebSocketCardLeaseClient`;
  `GpuArbiter.LockDef` has the components `card` and `need`, `GpuStatus` the component `cardHolder` (the old
  constructors stay). **An application needs a migration** that adds `gpus.arbiter_url varchar(2000)`,
  `gpus.arbiter_token clob`, `gpu_locks.card_models varchar(2000)` and `gpu_locks.card_containers varchar(2000)`.
  `GpuArbiter.cardArbiterIs(gpuUuid, endpoint)` tells the arbiter the card arbiter a GPU has now (`GpuService.saveGpu` /
  `deleteGpu` call it after the commit): the connection is closed when the GPU names none, another one, or is deleted
  (after the running jobs and the release when the card is held). A failed grant of the card gives the place back; an
  acquire that is cancelled or interrupted closes its connection, the next one connects again.
  New texts of `L`: `LABEL_CARD_ARBITER`, `LABEL_CARD_ARBITER_TOKEN`, `LABEL_CARD_MODELS`, `LABEL_CARD_CONTAINERS`,
  `LABEL_WAITING_FOR_CARD`, `HELP_GPU_CARD_ARBITER`, `HELP_GPU_LOCK_CARD_NEED`.
- `DialogShortcuts.submitWith(button, busy, fields...)`: the keys do nothing while `busy` says the button's work runs, for
  a button that turns into Stop while it works (a second Enter no longer stops what the first one started).

- **`AI.sendsReasoning(message)`**: whether the thinking of a message goes back to the model with it (an OpenAI-compatible AI as its
  `ReasoningPassthrough` says, any other AI `false`). An application that estimates the tokens of a conversation counts the reasoning of a
  message when it does.

### Changed

- `MarkdownEditor`: the preview keeps single line breaks; the two spaces at the end of a line that Markdown asks for are not needed.
- German texts address the user with "du" everywhere.
- **`WriteTransaction.begin` throws inside a read-only transaction** (`IllegalStateException`); it joins only a
  read-write one.
- **A saved login whose replaced secret is used again after its five minutes is deleted**: the cookie was copied, so
  both holders log in again.
- A request of an AI with a GPU lock that runs without it says so in the log (WARN): the lock no longer exists or its GPU
  was deleted (`GpuArbiter`, was DEBUG), there is no GPU service (`GatedInferenceService`) or no AI gate
  (`InferenceServicesImpl.forAI`). `GatedInferenceService` logs at DEBUG which lock a request takes.
- `ApiScope` is an interface, not an enum (`PlatformScope` is the enum): code that used `EnumSet`, `switch` or
  `ordinal()` on it, or `ApiScope.values()` as an array, needs a change (`values()` is a `Collection`); plugins are
  rebuilt. `ApiKeyService.create` / `update` take `Collection<? extends ApiScope>`; `/api/v1/me` also says the
  `method` and the key's `kind`.

### Fixed

- **A notification can be closed under a modal window that was opened after it.** The server dropped the click of its button, as of everything
  a modal window makes inert, so an error (which stays until it is closed) stayed above the window.
- **The keys of the page stay out of the windows over it.** `JavascriptLibrary.fireShortcutEvents` fires only in the window that has the
  focus (else the last one that covers the page): <kbd>Ctrl/Cmd+Enter</kbd> in the text area of a dialog reached the page below, not the
  dialog's own button (`DialogShortcuts`).
- **The model's text in the `RunCorner` can be scrolled while the model writes.** It follows the end until the user scrolls up and again when
  they are back at the bottom; an entry stays in the page when another run starts or ends. The text is longer (`Runs.Text.KEPT`), and it is in
  the browser only (`shownTextsForTest()`). `JavascriptLibrary.showLiveText(element, text, restart)` does the same for any small box.
- **A stream the caller ends itself (`InferenceAsyncController.terminateInference`) is over for everybody.** Its connection of the AI is
  given back, and the listeners (`InferenceListener`) hear that it was cancelled, with the text and the reasoning that came; it stayed
  *running* for them before. A service that wraps the callbacks of another uses `InferenceAsyncController.whenTerminated`.
- **A page keeps its updates when a tab from before a restart comes back.** With more than one tab open, the old tab reconnected with the
  number of the new page; Vaadin refused it and marked the connection of the new page as lost, which then showed changes from other threads
  only after its next request. `OwnPushConnection` (`ui`, found through `META-INF/services`) is lost only with its own connection. Nothing
  to change in an application.
- **A menu of a `MenuRegistry` follows the extensions.** `BuiltMenu.refresh(definition)` makes the items again when the definition has other
  entries, so an extension that is loaded or replaced while a page is open gets its items there; they were only hidden after the unload. What
  was added to the menu directly stays behind them, and a `MenuItem` of `get(key)` is not to be kept. New: `MenuRegistry.onChange(component,
  refresh)` for a menu that is always in the page. An application calls it for such menus and refreshes the others with a new definition.
- **A `FloatingWindow` that nearly fills the page stands in its middle.** One of 90vw or more was placed at the right and low, with uneven space around it;
  a tall one has the same space above and below it. Smaller windows stay at the right.
- **A page notices that its push connection is dead.** After the computer slept, the network changed or a proxy dropped the idle connection, the
  browser was not told: the page got no changes of other threads, and a window that was disabled until a worker enabled it stayed disabled
  until a refresh. `PushCheck` (`ui`, found through `META-INF/services`) has every page ask for an answer over the connection and opens a new
  one when none comes; the page gets what it missed. Nothing to change in an application.
- **Write transactions on virtual threads no longer block each other on a computer with few processors.** They waited for the
  write lock inside SQLite, which keeps the carrier thread; with as many waiting as there are carriers, the transaction that held
  the lock could not go on, and the others failed with *database is locked* after 10 seconds. `ReadWriteRoutingDataSource.Dialect`
  now lets one write transaction run at a time and the others wait in Java, in their order. Nothing to change in an application.
- **The logout of an application at the root context (`/`) goes to the login.** `LoginCheckRoute.logoutWithoutCookieClear` sent
  the browser to an empty address, for which it stays where it is: the page stood there with an ended session.
- **A transaction that is rolled back leaves nothing behind.** When it drew a new block of ids after its first write,
  Hibernate's generator committed the running transaction, and what was written until then stayed. `BaseEntity` draws its
  ids with `TransactionalIdGenerator` (`@TransactionalId`) inside the transaction; the `_SEQ` tables stay as they are, no
  migration is needed. An entity of an application with its own `@GeneratedValue` should use `@TransactionalId` too.
- **Two answers of a language model that start at the same moment no longer fail.** `FunctionCompiler` made the schemas of
  the functions with one generator that is not made for several threads, so the first use of two interfaces at once could
  end in a `ConcurrentModificationException`.
- The page's `lang` was `en` whatever the language of the interface, so screen readers, the spell check and CSS
  hyphenation went by English. `PageLanguage` sets `<html lang>` and the UI's `Locale` to the session's language, after
  every navigation (`PageLanguageInitListener`, in `META-INF/services`) and after the login;
  `JavascriptLibrary.setDocumentLanguage`.
- Texts made outside a request came in the default language: the language was read from the session scoped
  `SessionPoint`, which needs a request, so a `ui.access` from a worker or the cells of a grid sent with a push (a badge,
  a label of a row) were in English on a page in another language. `Localization` now keeps the session's language (and
  prompt language) in the Vaadin session as a request reads it, and uses that outside a request.

- **Saved logins no longer end after a restart with several tabs open.** Every use of the remember-me cookie gives it a
  new secret. After a restart all the tabs of a browser log in again at once with the same cookie: the first renewed it,
  the others failed and deleted the cookies, the renewed ones too, so the next page showed the login form. Now the
  secret before a renewal stays valid for five minutes (those requests get in without renewing it), the cookies of one
  login are checked one after another, and a failed check deletes the cookies only when the saved login is gone. A saved
  login now expires when it was not used for `persistentLoginInfoTTL`, not that long after it was made. Stored format
  of `savedLogins`: two optional fields (the previous hash and the time of the renewal); `PersistedLoginInfo`
  `getPreviousHashedSecret` / `getRenewed`.
- **Pairing behind a reverse proxy that ends TLS**: **Pair a device** put `http://` into the QR code (the server sees the
  proxy's plain call), and the proxy's redirect to `https://` turned the device's POSTs into GETs ("Use POST"). The
  dialog now takes the address the browser shows (unless the configuration has a public address or the user changed the
  field), and the OAuth links (`verification_uri`, the metadata) honor `X-Forwarded-Proto`
  (`OAuthServlet.scheme`).
- **Charts follow a theme switch**: switching between the light and the dark theme (`ThemeSwitch`) recolors the charts
  already on the page (`chart-connector.js` watches the page's `theme` attribute and `color-scheme` style and sets the
  text and grid colors in each chart's configuration); they kept the colors of the theme they were drawn in, the dark
  theme's light text unreadable on the light background. Each chart takes the colors of its own element; a chart whose
  element has left the page is destroyed.
- Counting the tokens of an AI with a GPU lock no longer loads its model outside the lock: while the GPU does not hold the
  lock (another lock is loaded, or the card arbiter gave the card to another program), the count is the local estimate,
  not a request to the model's server (which loaded the model over what the GPU held and ran out of memory). New
  `GpuService.holds(lockUuid)`.
- **An extended attribute set to null stays null on the object `save` returns.** Saving a detached entity returns the
  managed copy, whose attributes were read from the content stored before; an attribute cleared to null kept its old
  value there (the database was right), and a later save of that object brought it back
  (`ExtendableEntityListener.keepCleared`, called by `JpaExtendableRepository.save` / `saveWithoutModification`).
- **A memory leak in the browser:** the listeners some scripts of `JavascriptLibrary` put on `document` or `window` kept
  their element, and with it the whole window it was in, after the window was closed (every opening of a window with
  keyboard shortcuts, page visibility, an edge that loads more or a remembered reading position added to the page's
  memory until it was reloaded). They now go through `window.llmcOnPage` (held weakly, removed when the element is gone),
  and the page wide helpers (`llmcKeyCombo`, the clearing of the remembered selection) are made in the global scope, so
  they keep no element. `fireShortcutEvents`, `watchEdge`, `rememberReaderPosition`, `restoreScroll`,
  `watchPageVisibility`, `recordKeyCombo`, `fireOrganiseKeys`, `rememberSelectionOnContextMenu`.
- Enter pressed twice (or held) in a dialog clicked its button twice before the closed dialog left the browser: a Save
  saved twice. The keys of `DialogShortcuts.submitWith` now do nothing once the dialog of the button is closed, and
  `TextInputDialog` hands its text over once and closes before it runs the action.
- A double click on the main button of a dialog that closes ran it twice (the second click reached the button before the
  browser had closed the dialog): `DialogShortcuts.submitWith` now disables the button when its dialog closes and
  enables it again when the browser has closed the dialog (or the dialog opens before that), so a button disabled before
  the next opening stays disabled; `submitWith(button)` without fields gives only this guard.
- **A path hidden while a change waits for the workspace is not changed.** `VirtualFileSystem` asks what is hidden
  again under the lock of the workspace, right before every change.
- `JavascriptLibrary.keepClearOf` kept its listeners of the page (window resize, a body observer) and with them the
  root and anchor for as long as the page lived; they now hold the root weakly (`llmcOnPage`) and the observers are
  disconnected when the root has left the page.
- `CancellationToken.onCancel`: a listener added while the token is cancelled ran twice; it runs once.
- A query string of an API call with a `%` that is not followed by two hexadecimal digits was an internal error; it
  is a bad request (400).

## [1.0.0] - 2026-11-30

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
- `VirtualFileSystem.hiding(predicate)`: a view of the same files without the paths the predicate names (and what is
  below them): not listed, walked or read, nothing written, moved or copied over them, a folder with something hidden
  in it not deleted, moved or copied whole, the whole workspace not cleared, replaced or archived; `isHidden(path)`.
  `VirtualFileSystem.listening(listener)` and `VirtualFileSystem.Listener`: told of every change made through the view
  (written, created, moved, copied, deleted, cleared), after it succeeded and under the lock of the workspace.
  `checkWritable` refuses a hidden path.
- `WorkspaceBrowser.Source.actions(entry, refresh)`: the application's own buttons in the row of a file or folder,
  before its download and delete (none by default).
- `WriteTransaction`: a read-write transaction of the transaction manager with its own entity manager, for code that
  works on an entity manager outside a service (a data migration in batches): it holds the write lock from its start,
  so its first write after a read does not fail with `SQLITE_BUSY_SNAPSHOT` when another writer commits in between, and
  Hibernate allocates the ids of its new rows on its own connection.
- `AILimitService.hold(ai, promptTokens, reservedTokens)` and `AILimitService.Hold`; `LimitStatus.plus`.
- `ExtendableEntity.getDeletedIn()` / `setDeletedIn` and `RestorePoints.mark(entity, wasDeleted)` (code that sets
  `deleted` itself calls it); `TrashPolicy.afterPermanentDelete(deleted)`, after the commit of a delete for good, for
  work outside the database (`beforePermanentDelete` is database only).
- `MenuRegistry<K, H, T, I>` (`ui.menu`): the items of the menus of an editor that an application and its extensions fill,
  for any enum of menus `K`, host `H` and target `T`, with plain string keys; `MenuItemDefinition` (the application's item
  class extends it), `MenuDefinition`, `MenuNode` and `BuiltMenu` build them into Vaadin menus. Groups, positions, owners
  (`ExtensionRegistrations`) and the key bindings of the items are the registry's.
- `LoginRules` (`domain.security`): what a login may be (`isValid`, `check`, `sameName`); the text `L.MSG_LOGIN_NOT_ALLOWED`.
- `UserRepository.findStoredLogin(id)` and `findLogins()`.
- `UserService.create(user, password)` (a new user and its password in one step) and `rememberLogin(user, info)` (keeps
  a saved login of a user who has just logged in); `ApiDispatcher.authenticate(authorization)`,
  `handle(request, principal)` and `isExtensionUpload`.
- `RunScope.containerType()` (the entity class that names the container column of the jobs page, via
  `localizeDomainObject`; without one the column is *Target*), `Runs.getScope()`, `JobFormat.containerHeader(loc)`.
- `TrashPolicy.permanentDeleteHint()` and `permanentDeleteConfirmation()`: the application's texts for the delete for
  good of the trash.
- `NotificationServiceImpl.registerBuiltIn()` (overridable) and `registerBuiltIn(Source)`: an application's subclass
  adds its own built-in sources.
- Test-jar: `PlatformUITestBase` (Karibu-Testing, `karibu-testing-v24`: pages and dialogs tested on the server, with
  `notifications()`, `button(text)` and `routes()`), the test entities `TestShelf`, `TestCard`, `TestNote` (tables
  `test_*` of the test schema, which an application's schema check leaves out), `TestTrashPolicy`, `TestCommandScopeSource`,
  `TestPermissionUIFactory` and the commands `TestCommands`.

### Changed

- `MarginaliaExtension` is `ApplicationExtension`; the browser events, JS globals, custom elements and Handlebars
  data keys use the prefix `llmc` instead of `marginalia`.
- `LoginCheckRoute.getAppAdditionalInformation()` and `JobsView` are abstract; the application supplies its texts.
- No text names an application: `LABEL_USED_OUTSIDE_MARGINALIA` is `LABEL_USED_OUTSIDE_THIS_APPLICATION`,
  `LABEL_APP_DESC` left the library.
- `ProgressBarDialog.endWithoutResult()` and `isEndingWithoutResult()` are public, as are the menu, API and
  extension-log members applications used from the same package.
- **Breaking:** `JobService.log(FinishedJob)` is gone from the interface: the service is the sink of `Jobs` itself.
- **Breaking:** `UIPushGuard` moved from `ui.dialogs` to `ui`, `ExtensionService` from `domain.service` to
  `extensions` (next to the rest of the extension API): extensions are rebuilt with the new imports.
- `OwnedService` writes check the owner of the row in the database: `save`, `saveWithoutEvent`,
  `saveWithoutModification` and `delete` refuse (`SecurityException`) a row of another user, or giving a row or a new
  entity to another user, unless the current user is an administrator; without a session nothing is checked.
  `OwnedRepository.findStoredOwnerId(id)`. `OwnedServiceImpl.save` carries `@CommonTx` itself. Work of the
  application for every user runs inside `ApplicationWork.call(...)` (the migrations of `ApplicationInitializer` do),
  bookkeeping of a service in `saveWithoutModificationOrOwnerCheck`.
- **Breaking:** `BaseServiceImpl.getRepository()` is protected (only the service itself uses its repository); the fields
  of `SessionInformation` are package-private, read with `getMainUi()`, `getHttpSession()`, `getVaadinSession()` and
  `getUser()`.
- **Breaking:** `MenuKind` and `StoryMenuKeys` are gone: the kinds of menus are the application's enum (`MenuGroup<K>` is
  generic), the keys of its items the application's constants.
- **Breaking:** the runs speak of containers, not books: `Runs.Builder.container(entity)`, `Run.getContainerId()`,
  `getContainerName()`, `Runs.ofContainer(id)`, `Hold.containerId()`, `Runs.CONTAINER_WINDOW` (`"container-window"`);
  `FloatingWindow.container(entity)` and `WindowRun.container(entity)` (were `book`), the parameter of `setParts` /
  `holdParts`; `ActiveJob.containerName()`; the source of `FloatingWindow` is `"floating-window"`. The parameter of
  `UsageContext.open` and of the inference services is a context id.
- **Breaking:** what belonged to one application left the library: `BookHelpTools`, `BookHelpToolsImpl` and
  `BookDataSource`; the shortcuts `ShortcutActions.STORY_*` and `ORGANISE_*` (only the dock's `DOCK_*` stay and are
  registered by default); the notification sources and constants `GENERATION`, `ANNOTATE`, `REDRAFT`, `IMPERSONATE`;
  the texts `LABEL_BOOK`, `LABEL_TAG_BOOKS`, `LABEL_SEARCH_THIS_BRANCH`, `LABEL_STORY_GENERATION`,
  `LABEL_OPEN_NEW_TURN_FORM`, `LABEL_GENERATE_FROM_NEW_TURN_FORM`, `LABEL_SAVE_EDITED_PART`.
- **Breaking:** the templates know no story. `TemplateContext` lost the point of view character, the present characters,
  the scene, the narrative settings, the book, the latest summary and `summaryLookup` (an application keeps them in its
  subclass), `getStoryMessages` / `setStoryMessages` are `getMessages` / `setMessages`, and `fork()` is final (a subclass
  overrides `newInstance()` and `copyTo(copy)`). `TemplateData.user()`, `character()`, `notCharacter()`, `description()`,
  `scenario()`, `summary()` and `closestSummary(n)` render empty unless the data class overrides them (`group()` falls back to
  `character()`); `position(n)` is protected. New: `TemplateData.newContext()`, `TemplateContext.describedProperties()` (the
  hints of a field read them instead of a fixed list), `Macros.describe(signature, key)`; `MacroDefinition` and
  `MacroHint` take a `LocalizationKey`. The texts `DESC_TEMPLATE_NARRATIVE_POV`, `NARRATIVE_TENSE`, `STYLE`,
  `POV_CHARACTER`, `SCENE_SETTING`, `PRESENT_CHARACTERS`, `MANUSCRIPT_NAME` and `MANUSCRIPT_DESCRIPTION` are gone, the
  descriptions of the macros and of `instructions` speak of a user, a character and messages.
- `LABEL_RUNS_ON_BOOKS` is `LABEL_RUNS` (*Runs*); `MSG_RUNS_NONE`, `ENUM_API_SCOPE_READ`, `MSG_DELETE_PERMANENTLY_HINT`
  and `MSG_CONFIRM_DELETE_PERMANENTLY` speak of objects and data, in every language.
- The Javadoc, the comments and the developer manual name no application: the examples use neutral names (an item,
  a document) and the links to an application's classes are gone. No code, text or stored name changed.

### Fixed

- Section 4 of the audit (concurrency and behaviour): parallel requests of a user can't overshoot a token limit
  together (`AILimitService.hold`: the check and a hold of the prompt plus half the response budget in one step, given
  back after the first round, expiring after 15 minutes); a restore brings back only what the same delete took
  (restore points: `ExtendableEntity.deletedIn`, `RestorePoints`), not what was deleted on its own before; the cleanup
  analyses in a read-only transaction and purges in a short write one (the write lock is no longer held for the
  analysis), reading the soft references once per transaction; the GPU locks cache no longer keeps a read that a change
  overtook, and an `Error` in a switch or in the steps before a job no longer leaves the turn taken.
- `TrashService.find` no longer reads every deleted row for each page: each type reads at most `offset + limit` rows
  (the id and the time, sorted and limited by the database), the uuid, owner and label are read for the rows of the
  page only. The order and the pages are the same.
- Security (the low findings of the audit): the variables of a GPU step are made safe for where they go (control
  characters removed in the name, address and headers, the address percent-encoded, a JSON body escaped), so a model id
  can't add a header; `OutboundAddressGuard.isPrivate` also refuses 198.18.0.0/15, 240.0.0.0/4 and 6to4 addresses;
  a failed login of an unknown user no longer logs the typed name; `Configuration.encrypt` encrypts a typed value that
  only starts with `enc:` (it was stored in plain text and then read as lost); new secret keys are 256 random bits
  (were a UUID); templates read nested values through `GuardedValueResolver` (getters and maps, methods only of the
  JDK's types, never a user, an AI, the configuration or reflection) instead of Handlebars' defaults;
  `DatabaseBackupService.createScheduledBackup` and `JobService.persist` (outside the job log's own thread) are for
  administrators; the trash skips another user's key like a missing one instead of throwing `SecurityException`; the
  end of a session (logout, password change, timeout) stops the generations its pages started (`Runs.stopGenerationsOf`),
  agents keep running.
- A login is the name of the user's data folder and was not checked: one with `..` or a path separator put the folder
  (uploads, backups) outside the data folder or onto the folder of another user, and two logins that differ only in
  case shared a folder on macOS and Windows. `UserService.save` now refuses such a login for a new user and for a
  rename (`IllegalArgumentException`; `IllegalStateException` when another user has it in any case), and
  `isLoginAvailable` ignores the case. Logins that exist are not touched.
- Renaming a user left their files in the folder of the old login. The folder is moved with the login, the other
  sessions of the user are ended, and a rename onto a folder that exists is refused.
- `UserDialog`: a login, name or role changed together with the password was not saved.
- The HTTP API read the body of a call (up to 16 MB, 256 MB for the upload of an extension) before it checked the key,
  so callers without a key could fill the memory of the server. `ApiServlet` checks the key first and reads no body
  without a valid one; the 256 MB limit is only for a key with the scope `EXTENSIONS`.
- `Configuration.allowPersistentLogin` had no effect. Switched off, the login page no longer offers to save the login,
  a saved login from before is not accepted (its cookies are deleted) and `UserService.authenticateFromCookie` returns
  null.
- **Breaking for callers without a user:** `UserService` checks who writes a user (was left to the screens): `save` of a
  new user and `create` need an administrator once a user exists, `save` of an existing user an administrator or the
  user themselves (who can't set their own administrator flag), `changePassword` an administrator or the user, `delete`
  an administrator; `SecurityException` otherwise. A login page that saved the user to keep a saved login calls
  `rememberLogin` instead (`LoginCheckRoute` does). Tests: `TestUserService` runs with the checks off, `setGuarded(true)`
  switches them on.
- A login hashed the password inside a write transaction, which holds the only write lock of the database: several
  logins at once (or a flood of wrong ones) stalled every save of the application. `UserService.authenticate` now
  hashes with no transaction open and takes the write lock only to store a failure, the end of a lockout or an upgraded
  hash; the usual login takes none. Failures of parallel attempts add up, and an address that is blocked is answered
  without a hash.
- The developer site: the page of the HTTP API (`manual/api.md`, at `/api/`) was overwritten by the Javadoc, so its link
  opened the Javadoc. The Javadoc is at `/javadoc/` now (`tools/docs_build.sh`, the links of the manual and the README).
- Reloading the page could log the user out: the session watcher ended a session at the moment it had no live page,
  which is the case between the old page of a reload and the new one. It now waits 30 seconds
  (`SessionManager.setPageGrace`) for a new page.
- The log of an extension lost the stack trace of a call without arguments (`log.warn("text", e)`): only the message was
  written. The throwable is written to the extension's log and handed to the application log.
- `UserDialog` failed to save (an internal error, a stale save) when the user's row was written while the dialog was open:
  a wrong current password in the user's own dialog, or a login of the user while an administrator edits them. The
  dialog now writes the form onto the user as stored.
- The hint of the macro `join` showed `{{join::, ::a::b}}`, whose separator is trimmed to `,`; it shows `{{join::,::a::b::c}}`.

[Unreleased]: https://github.com/enerccio/llm-vaadin-commons/compare/v1.0.0...HEAD
[1.0.0]: https://github.com/enerccio/llm-vaadin-commons/releases/tag/v1.0.0
