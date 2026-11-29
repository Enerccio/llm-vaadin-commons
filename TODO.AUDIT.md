# Audit: open changes

What the audit of November 2026 found and did not fix. Packages are under `com.github.enerccio.llm.commons`.

Already fixed (see `CHANGELOG.md`): the login as a folder name, the API reading the body before the key,
`allowPersistentLogin`, the write checks of `UserService`, the password hash inside the write transaction, the session
watcher ending a session during a reload.

The public API (pass 3) was a survey of the extension-facing surface, not a read of every class. The test gaps
(pass 5) were found by which classes the tests name, not by a coverage tool.

## 1. Application neutrality (breaking for plugins and for Marginalia)

The platform never names Marginalia, but it has story concepts in its API. Each rename needs the plugins, Marginalia's
own code, the `@PublicAPI` annotations and the developer docs changed with it.

- [x] **Runs speak of books.** `domain.service.run.Runs`: `Builder.book`, `Run.getBookId`, `Run.getBookName`,
      `ofBook`, `generationOf(bookId)`, `Hold.bookId`, the constant `BOOK_WINDOW` (`"book-window"`). The runs already
      have a neutral model (`RunScope`: containers and items), the names should follow it (`container`).
- [x] **Widgets on the runs.** `ui.widgets.FloatingWindow`: `book(...)`, `setParts`, `holdParts`, `SOURCE`
      (`"story-window"`). `ui.widgets.WindowRun.book(...)`. `ui.components.RunCorner` shows `getBookName`.
- [x] **Usage.** `domain.service.UsageContext.open(BaseEntity book)`; the parameter `book` through
      `OpenAICompatibleInferenceService` and `GatedInferenceService`; `RequestActivity.generate(book)`.
- [x] **Jobs page.** `ui.main.JobsView` ("Runs on the books"), `ui.jobs.RunsGrid` and `ActiveJobsGrid` (column
      `LABEL_BOOK`), `domain.service.job.ActiveJob` and `Jobs` (the field `book`).
- [x] **Help tools about books.** `domain.service.manual.BookHelpTools`, `BookDataSource`, `BookHelpToolsImpl`, with
      the model-facing tools `list_folder`, `search_books`, `get_book_settings` and their descriptions. They belong to
      Marginalia (the platform keeps `ManualTools`, `HelpTools`, `AdminHelpTools`).
- [x] **Shortcuts.** `ui.shortcuts.ShortcutActions.STORY_*` and `ORGANISE_TAG_BOOKS`, registered by default in
      `ShortcutRegistry` (new turn, generate, stop, swipe, regenerate, edit, save edited part, command bar, search this
      branch, annotate, search and replace). The application should register its own actions.
- [x] **Notification sources.** `domain.service.impl.NotificationServiceImpl` registers "Story generation", annotate,
      redraft and impersonate as built in. The application should register them.
- [x] **Texts in `L`.** `LABEL_BOOK`, `LABEL_TAG_BOOKS`, `LABEL_SEARCH_THIS_BRANCH`, `LABEL_STORY_GENERATION`,
      `LABEL_RUNS_ON_BOOKS`, `MSG_RUNS_NONE`, `ENUM_API_SCOPE_READ` ("Read: books ..."),
      `MSG_DELETE_PERMANENTLY_HINT` and `MSG_CONFIRM_DELETE_PERMANENTLY` (story parts, lorebook entries),
      `LABEL_OPEN_NEW_TURN_FORM`, `LABEL_GENERATE_FROM_NEW_TURN_FORM`, `LABEL_SAVE_EDITED_PART`. Move to `M_L` or
      reword, in every bundle (EN, JP, FR, ES, DE, KO, IT, and ZH in the extensions repository).
- [x] **Templates (lower).** `domain.templates.TemplateContext` and `TemplateData` carry scene, branch, summary,
      group and scenario. It is the SillyTavern macro model; decide whether it stays in the platform as it is.

## 2. Public API before it freezes

- [x] **JVM-wide static state.** `Runs` (`setScope`, the run list, listeners), `Jobs` (`setOwnerResolver`: the last
      context wins; sinks), `InferenceSession` listeners, `StaleSaves.setMode`. Every Spring context in the JVM shares
      them (the tests keep several; `JobServiceImpl` already works around it for `JobRecorder`). Decide: document as
      one application per JVM, or move the state into beans. Documented (`manual/architecture.md`, Runs and jobs): the
      state is per webapp classloader (Jetty and Tomcat give each WAR its own, the desktop app is one WAR in an
      embedded Jetty), only the tests share it.
- [x] **Service interfaces leak the repository type.** `BaseService<T, R extends BaseRepository<T>>` and its
      subinterfaces, with a public `getRepository()` on `BaseServiceImpl`. A plugin that names a service names its
      repository too. Kept: `R` is bound to the repository *interface*, no method of the service interfaces uses it
      (it is erased, so a changed repository does not break a compiled plugin), and plugins get the services by
      their interface, which has no `getRepository()`. `BaseServiceImpl.getRepository()` is protected now (nothing
      outside the service called it), so nothing can go around a service's checks.
- [x] **`throws Exception`** on about 209 methods of the service interfaces in `domain.service`. Hard to narrow after
      the freeze. Kept on purpose: a service call can always fail (the database above all, whose Hibernate and
      Spring exceptions are unchecked and would otherwise go unhandled), so every caller must deal with a failure; it
      also carries the checked exceptions some services throw (I/O of files and backups, security, interrupts)
      through the Spring proxies. Narrowing later
      is binary compatible (the JVM does not check `throws`) and breaks only source that catches a specific checked
      exception, not the usual `catch (Exception e)`.
- [x] **`bound.SessionInformation` is public mutable fields** (`mainUi`, `boundSession`, `boundVaadinSession`,
      `boundUser`, `accessAttributes`, `initialized`, `withoutPageSince`). Getters, and the watcher's field not public.
      Done: the fields are package-private (only `SessionManager` writes them; no application or plugin used them),
      `getMainUi`, `getHttpSession`, `getVaadinSession`, `getUser` read them.
- [x] **Misplaced classes.** `ui.dialogs.UIPushGuard` is not a dialog; `domain.service.ExtensionService` is apart
      from the rest of the extension API in `extensions`. Moved: `ui.UIPushGuard`, `extensions.ExtensionService`.
- [x] **`OwnedServiceImpl.save` has no `@CommonTx`**, unlike `saveWithoutEvent` and `saveWithoutModification` next to
      it. It is taken to inherit the annotation of `BaseServiceImpl.save`; not tested on its own. Add the annotation.
- [x] **Owned services scope reads only.** `save` and `delete` of `OwnedService` do not check the owner; the callers
      do (`findForUser`). Write it into `manual/entities-and-services.md`, or add the check as `UserService` now has.
      Done: `OwnedServiceImpl` checks the stored owner on every write (administrators and work without a session
      pass), `OwnedCrudContract` tests it for every owned entity; documented.

## 3. Security, low

- [x] **GPU step variables are inserted raw.** A model id comes from any user with `CREATE_AI`; a line break in it
      adds a header to the step's HTTP request. Refuse control characters, encode by place (URL, header, body).
- [x] **`CREATE_AI` reaches the server's network.** A user who may create an AI can point it at an internal address.
      `OutboundAddressGuard.isPrivate` also misses 198.18.0.0/15, 240.0.0.0/4 and 6to4 addresses. The ranges are
      added; the address of an AI stays unchecked on purpose (local model servers), documented in `manual/security.md`.
- [x] **Failed logins log the typed user name** (`UserServiceImpl.authenticate`); a password typed into the name field
      lands in the log.
- [-] **A cleared password leaves the account open**: anyone logs in with the user name alone until the user sets a
      password (`UserService.clearPassword`). A one-time token, or a time limit. Kept on purpose: the way out will be a
      password reset by mail, once there is a mail server and users have an e-mail address.
- [x] **`Configuration.encrypt` passes through a value that starts with `enc:`**, so a stored text of that form is
      taken as already encrypted.
- [x] **The secret key comes from a UUID** (122 random bits, not 256). Use `SecureRandom` for new keys.
- [x] **Handlebars default resolvers** apply to nested template values (properties and methods of the objects a
      template is given).
- [x] **`DatabaseBackupService.createScheduledBackup` is not admin-only.**
- [x] **Running work survives a logout or a password change** (generations, agents keep going on the ended session).
      The generations of the ended session stop; agents keep going on purpose.
- [x] **`JobService.persist` and `log` are unguarded**: any code can write job history.
- [x] **The trash tells that an id exists**: a key of another user's object throws `SecurityException`, a key that
      does not exist is skipped (`CleanupServiceImpl.deletedAccessible`).

## 4. Concurrency and behaviour, low

- [x] **Token limits can be overshot** by parallel requests: `AILimitService.check` runs before the request, the
      count is added after it.
      Done: `AILimitService.hold` checks and reserves in one step (prompt + half the response budget), closed after the
      first round or a failure, 15 minutes expiry; the extension AIs still use `check`.
- [x] **`GpuServiceImpl` snapshot cache can go stale** after a change of the locks.
      Done: a change counter; a read that a change overtook is not kept.
- [x] **`GpuArbiter.switchTo` and `recheck` have no `finally` for an `Error`**; a turn can stay taken.
      Done: any `Throwable` before the end frees the turn and fails the waiter; an `Error` is thrown on.
- [x] **Cleanup is one write transaction** (`CleanupServiceImpl.purge`): it holds the write lock for the whole run,
      and a soft reference check (`edgesByTarget`, not persistent) loads the whole referrer table each time.
      Done: the analysis in a read-only transaction, the purge in a short write one (analysed again when the trash
      changed), the soft references read once per transaction.
- [x] **`deletePermanently` calls `TrashPolicy.beforePermanentDelete` before its checks** and relies on rollback;
      what the hook does outside the database is not undone.
      Kept in that place (what it moves no longer blocks the delete), the contract says database only;
      `afterPermanentDelete` after the commit for work outside it.
- [x] **Restore brings back too much**: everything deleted that the restored object owns, also what the user had
      deleted on its own before (`CleanupServiceImpl.deletedOwned`).
      Done: restore points (`ExtendableEntity.deletedIn`, one per transaction of the delete); a restore brings back the
      owned rows of the same one.
- [x] **`TrashService.find` loads every deleted row** of every type and pages in memory. Now each type reads at most
      `offset + limit` rows (id and time, sorted by the database), the page is cut from their merge and only its rows are
      read in full.
- [x] **Session grace**: in the app only reloads were tried; that a session with its tab closed still ends after the
      30 seconds is covered by the unit test of the decision only.
      Done: `SessionWatcherTest` runs `checkSession` on a session with fake pages (closed tab, reload, a session in use).

## 5. Test gaps

How it was measured: which platform classes the platform's tests (120 files, 899 tests) and Marginalia's tests name,
by class, interface and bean name. A name in a test is not coverage, and a class reached only through another one is
missed; no coverage tool was run. Of 391 classes, 214 (31,600 of 70,600 lines) are named in no platform test; about
half of that is UI.

**The main gap: features of the platform that only Marginalia's tests cover.** A change in the platform repository
passes its own suite and breaks in the application. Each of these needs tests on the platform's own context
(`PlatformTestBase`, test entities in `platform-test`):

- [x] **Cleanup and trash** (`CleanupServiceImpl`, 1,222 lines: the reference model, the purge plan, restore,
      permanent delete, who may see what). Platform: only `ResourceGarbageServiceTest`. Marginalia: 26 test files.
      Done: `CleanupAndTrashTest` (19) on the test entities `TestShelf`, `TestCard`, `TestNote` and `TestTrashPolicy`; `TrashGridTest` for the page.
- [x] **Templates and macros** (`MacroTranslator`, `ExpressionEvaluator`, `Macros`, `MacroHelpers`,
      `TemplateServiceImpl`, about 1,600 lines). Platform: `TemplateHelpersTest` only.
      Done: `TemplateMacrosTest` (13). The hint of `join` showed a separator that is trimmed; fixed.
- [x] **Extension verification and weaving** (`instruct/verify/ExtensionVerifier`, `ContextInterpreter`,
      `ContextValue`, `ExtendableWeaving`, `ExtendableMethodVisitor`, about 2,000 lines). Platform:
      `PublicAPISignatureTest` only; a decorator that runs before and after a method, and one that replaces the return
      value, are not tried here.
      Done: `ExtendableDecoratorTest` (6: before, after, a replaced return value, in registration order) and `ExtensionVerifierTest` (4, with a good and a bad plugin).
- [x] **Commands** (`CommandService`, `CommandContextImpl`, `CommandValues`, `CommandRun`). Platform: the help and the
      line parser only. Marginalia: 29 files.
      Done: `CommandServiceTest` (11) with `TestCommands` and `TestCommandScopeSource`; `CommandBarTest` for the bar.
- [x] **Tags** (`TagServiceImpl`, `TagRelationServiceImpl`, `JpaTagRelationRepository`), **text search**
      (`search/replace/TextSearch`), **settings** (`SettingService`), **`StaleSaves`**, **`DatabaseCheck`**, the
      **restore of a database backup** (the schedule is tested, the restore is not), the **manual** (`ManualParser`,
      `ManualIndex`, `ManualServiceImpl`), **extended attributes** (`ExtendableEntityListener`: serialise, read back,
      the `attributes` of extensions).
      Done: `TagServiceTest`, `TextSearchTest`, `SettingServiceTest`, `StaleSavesTest`, `DatabaseRestoreCheckTest` and `DatabaseBackupServiceTest` (the restore), `ManualParserTest`, `ExtendedAttributesTest`.
- [x] **The HTTP API.** `ApiDispatcher` has four route tests and five servlet tests here; the scopes, the errors and
      the calls on targets are tested in Marginalia (`ApiDispatcherTest`).
      Done: `ApiDispatcherTest` (12) ported, without the calls on books and folders (Marginalia's).

**Named in no test of either suite:**

- [x] **Sessions.** `SessionManager` beyond the grace decision: `userLoggedIn`, `getOpenedSessions`,
      `runForUsers`, the close listeners; and `UserServiceImpl.endSessions` (a password change or a rename ends the
      other sessions: asserted nowhere).
      Done: `SessionManagerTest` (6, fake sessions), with `endSessions` on a password change and a rename.
- [x] **Secrets.** `Configuration.encrypt` / `decrypt` (round trip, a wrong key, the `enc:` prefix; one use in
      Marginalia's tests, none here), `InferenceServices.protectSecret` / `revealSecret`.
      Done: `SecretEncryptionTest` (+5).
- [x] **Extension install.** `OsgiService.installPackage`, stop, start, uninstall, the log (one use in Marginalia).
      Done: `ExtensionInstallTest` (8, a real Felix in a folder of the test). Found: the extension log dropped the throwable of `log.warn("text", e)`; fixed.
- [x] **`ObservedInferenceService`** (402 lines) by name; `InferenceListenerTest` may reach it. Check, then test the
      error and cancel paths.
      Done: `InferenceListenerTest` reaches it (failure was tested); a stopped request is now (`stoppedRequestIsReportedAsCancelledWithWhatCame`).
- [x] **`OpenAICompatibleInferenceService`** (1,525 lines) and **`GatedInferenceService`** (629) are reached through
      `MockLLMServer` in 8 inference tests; not checked which paths (retries, a stream cut in the middle, a cancelled
      request giving back the gate and the GPU lock, the usage of a failed request).
      Done: `InferenceFailurePathsTest` (6): a 5xx retried as often as the AI says, a 400 not, a cut stream keeps what came (as Marginalia relies on), a stop gives back the gate and the GPU lock, a failed or stopped request its hold on the limit. No leak found.
- [x] **`FunctionCompiler`** (205 lines), **`VirtualGlob`**, **`DetachedRequestAttributes`**,
      **`NaturalOrderComparator`**, **`PluginLocalizationBundle`**, **`ApiTargets`**, **`JpaJobRepository`** search and
      purge filters, **`ThreadUtils`**, **`UIPushGuard`**.
      Done: `VirtualGlobTest`, `NaturalOrderComparatorTest`, `DetachedRequestAttributesTest`, `PluginLocalizationBundleTest`, `ApiTargetsTest`, `ThreadUtilsTest`, `UIPushGuardTest`, `FunctionCompilerTest`; the job filters are `JobServiceTest`. Found: a recursive record as a parameter of an `@LLMFunction` is refused (`INLINE_ALL_SCHEMAS`), so `hoistDefinitions` never has anything to move; pinned, not changed.
- [x] **Migrations.** One mention of Flyway in the platform's tests: no test that the migrations of the platform
      build a schema the entities validate against from an empty database and from an older one.
      Covered: every test context migrates an empty database and Hibernate validates against it; `PlatformSchemaTest` (Marginalia) checks the test schema matches the application's. A database of an older version with rows in it is not migrated in a test (open, optional).
- [x] **UI.** 9,500 of 18,700 lines of `ui` are named in no test of either suite (`TabDock`, `CommandBar`,
      `HTabSheet`, `TrashGrid`, `PermissionsDialog`, `UserDialog`, the admin panels, `LoginCheckRoute` beyond the
      cookie encoding). The login page (`LoginCheckRoute`) and `UserDialog` decide who gets in; they were tried by hand
      in this audit only.
      Done with Karibu-Testing (`PlatformUITestBase`): `UserDialogTest`, `LoginCheckRouteTest`, `TrashGridTest`, `PermissionsDialogTest` (with `TestPermissionUIFactory`), `HTabSheetTest`, `CommandBarTest`, `ApiKeysViewTest`, `AILimitsDialogTest`; `TabDockTest` moved from Marginalia (58 of its tests; the 15 of the story part stay there). Found: `UserDialog` saved a stale copy after a login wrote the user (a wrong current password first); fixed. Not yet: the GPU dialogs, `TagsView`, `UsageDialog`, `ExtensionLogDialog`, `JobsView`.

- [x] **For the findings of this audit that are still open**, a test that fails today would pin each one: a line break in a
GPU step variable, the addresses `OutboundAddressGuard` misses, `encrypt` of a text that starts with `enc:`, parallel
requests against a token limit, an `Error` in `GpuArbiter.switchTo`, `createScheduledBackup` as a non-administrator.
      Done: each has its test (`GpuStepVariablesTest`, `OutboundAddressGuardTest` with 198.18/15, 240/4 and 6to4, `SecretEncryptionTest`, `AILimitServiceTest`, `GpuArbiterTest`, `DatabaseBackupScheduleTest`).

## 6. Not done

- [x] Marginalia: the platform pointer and `CHANGELOG.MD` for the commits `f967f49` and `2d1e0bf`.
