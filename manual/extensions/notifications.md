---
label: Notifications
order: 600
covers:
  - src/main/java/com/github/enerccio/llm/commons/domain/service/NotificationService.java
  - src/main/java/com/github/enerccio/llm/commons/ui/widgets/DesktopNotifier.java
  - src/main/java/com/github/enerccio/llm/commons/ui/notifications
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/settings/NotificationSettings.java
  - src/main/java/com/github/enerccio/llm/commons/ui/components/RunCorner.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/NotificationServiceImpl.java
  - src/main/java/com/github/enerccio/llm/commons/ui/notifications/NotificationSettingsEditor.java
  - src/main/java/com/github/enerccio/llm/commons/ui/JavascriptLibrary.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/OsgiServiceImpl.java
verified: 8e4b4ba
---

# Desktop notifications

A user who starts a long run of a model can ask the browser to tell them when it is over (the notification settings of the user,
`NotificationSettingsEditor`). Code that runs a model (of the application or of a plugin) takes part in two steps: it **registers a source**, so the run is in the user's list, and it **reports the end of a run**.

## Registering a source

```java
@Autowired
private NotificationService notificationService;

// onExtensionLoad
notificationService.register(bundle.getSymbolicName(),
        new NotificationService.Source("myplugin.review", () -> T.localized(REVIEW), false));
```

| Argument | |
|---|---|
| `owner` | The symbolic name of the bundle (the application's own sources use the application id). Everything a bundle registered is removed when it is unloaded (`OsgiServiceImpl`), you need not unregister; `unregister(id)` is there for a source that goes away while the plugin stays. |
| `id` | Stable and unique. The convention is the key of the plugin (the key of its data) plus the run: `KEY + ".review"`; keep it in a `public static final String NOTIFY_...` of the extension class. It is what the settings of the users store, so do not change it between versions. |
| `name` | A `Supplier` asked every time the list is shown, so it follows the language of the session: `() -> T.localized(NAME)` (see [Localization](../localization.md)), never a text looked up once. A supplier that throws is replaced by the id. |
| `hasAutomatic` | `true` when the run also starts by itself, without the user opening a dialog. The list then has two entries, *Name* and *Name (automatic)*, that the user chooses apart. |

The platform's own sources are the summaries (`SUMMARY`, `RESUMMARIZE`) and the help assistant (`HELP_ASSISTANT`). An
application adds its own as built in by subclassing `NotificationServiceImpl` (its bean in the Spring XML) and overriding
`registerBuiltIn()`: it calls `registerBuiltIn(Source)` for each (owner: the application id) and `super.registerBuiltIn()`
before or after them, as it wants them listed.

What a user chose stays in their settings when the plugin is not loaded and applies again when it is back; saving the tab does not drop it.

## Reporting the end of a run

```java
new DesktopNotifier(ui).finished("myplugin.review", false, document.getName());   // ended well
new DesktopNotifier(ui).failed("myplugin.review", false, document.getName());     // ended with an error
```

- Call it where the UI is changed (inside `ui.access`): `DesktopNotifier` is `@Configurable` and reads the settings of the current user.
- Do not call it for a run the user stopped.
- `automatic` says the run started by itself. Only the entry of that kind decides: a user who checked *Name* is not told about the automatic
  run, a user who checked *Name (automatic)* is not told about the one they opened. A source registered with `hasAutomatic = false` ignores the flag.
- `detail` is a second line (the name of what the run worked on), `null` for none.
- It never throws. Nothing is shown when notifications are off, the entry is not chosen, the source is not registered, the browser does not
  allow them, or the user is looking at the page.

A run that may end after the page that started it is gone (the tab was closed) can let the panel of the runs say it: declare the source
on its run of the registry, `Runs.run(...).notifies("myplugin.review", false, document.getName())`, and end the run with how it went,
`run.end(Runs.Outcome.FINISHED)` or `FAILED`. When the run's page is gone at its end, the panel (`RunCorner`) of one live page of the same
user sends the notification; a stopped run (`STOPPED`, also any run that was asked to `stop()`) sends nothing. The page that started it,
when it is still there, keeps calling `DesktopNotifier` itself as above: the panel stays quiet then. See
[Runs and jobs](../architecture.md#runs-and-jobs).

## How it works

`NotificationService.prepare(source, automatic, outcome, detail)` returns the `Notice` (title, body, tag) or `null`; the body is *"&lt;name&gt; finished"* /
*"&lt;name&gt; failed"* in the user's language. The tag is the key of the entry, so two notices of the same entry replace each other in the browser.
`DesktopNotifier` sends the notice with `JavascriptLibrary.showDesktopNotification`, which shows it only when the browser's
`Notification.permission` is `granted`, the page is hidden or has no focus, and the page is a secure context (HTTPS or `localhost`); on
browsers where `new Notification` is refused (phones) it goes through the service worker.

The choice is stored in `NotificationSettings`, a `Setting` row per user (`@DiscriminatorValue`, listed in `persistence.xml`, no migration) with the
extended attributes `enabled` and `chosen` (the keys of the entries: the source id, and `id.auto` for the automatic run).

The permission belongs to the browser and is not stored. The check box of the tab is the switch of the user (`NotificationSettings.enabled`, what
`prepare` checks) and only enables the buttons; the button **Register this browser** is watched by `JavascriptLibrary.watchNotificationPermission`, which
asks the browser from the click itself (browsers refuse the request otherwise) and sends the answer back as the event `llmc-notification-permission`;
`NotificationSettingsEditor` shows the state and says why when the click did not get the permission. A browser that was not registered shows nothing, whatever
the user chose.

