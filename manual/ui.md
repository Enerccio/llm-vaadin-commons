---
label: User interface
icon: browser
order: 560
covers:
  - src/main/java/com/github/enerccio/llm/commons/ui
  - src/main/java/com/github/enerccio/llm/commons/CssStyles.java
  - src/main/resources/META-INF/frontend
verified: e292d81
---

# User interface

The UI is Vaadin Flow: components live on the server, the browser renders Vaadin's web components (Lumo theme). There
is almost no hand-written frontend code: one stylesheet, the connectors of a few [custom components](custom-components.md)
and the scripts of `JavascriptLibrary`.

## Building blocks

| Package | |
|---|---|
| `ui.main` | `LoginCheckRoute` (pages that log in), `JobsView`, `ApiServlet`, `HealthServlet`, `CssRegistry` |
| `ui.dialogs` | `ConfirmDialog`, `TextInputDialog`, `ListSelectDialog`, `ErrorDialog`, `ProgressBarDialog`, `CommandProgressDialog`, and the dialogs of the library's entities: `AIDialog`, `ProtocolDialog`, `UserDialog`, `AILimitsDialog`, `UsageDialog`, `GpuDialog`, `GpuLockDialog`, `GpuStepDialog`, `ToolSelectionDialog`, `ExtensionLogDialog`, the permissions dialog |
| `ui.workspace.parts.admin` | Panels of an administration page: database backups, GPUs, jobs, ... |
| `ui.widgets` | `Notification`, `DialogFocus`, `DialogShortcuts`, `TabDock`, `FloatingWindow`, `HostWindow`, `ScrollPanel`, `ResizableTextArea`, `TagMultiComboBox`, `ModelProtocolPicker`, `GpuLockSelect`, `ToolSelectionButton`, `TemplateHints`, `TrashGrid`, `WordDiffView`, `WorkspaceBrowser`, `LanguageSelector`, `ThemeSwitch`, `ChartJs`, `GraphView`, `MarkdownEditor`, ... |
| `ui.components` | `CommandBar` and its result views, `TagsView`, `ApiKeysView`, `RunCorner` (the panel of the runs), `InvalidExtensionsWarning`, `BuildInfoFooter`, `TreantTree` |
| `ui.menu`, `ui.shortcuts` | Menu definitions (`MenuGroup`, `MenuPath`, `MenuPosition`), key bindings (`ShortcutRegistry`, `KeyBindingsEditor`) |
| `ui.notifications` | The settings of the desktop notifications ([Notifications](extensions/notifications.md)) |

Most of them are `@Configurable` (created with `new`, services injected) and many are `@Extendable`, so plugins can
decorate them ([Extendable hooks](extensions/extendable.md)).

## Conventions

**Texts** come from `Localization` (`loc.getValue(L.X)`), never literals, and are looked up when shown: the language
is the session's ([Localization](localization.md)).

**Notifications.** `Notification.success(message)` / `error(message)` escape the message; pass `htmlEscape = false`
only for markup the code wrote itself, never for text a user, a model or a server gave.

**Dialogs that take input** put the cursor into their first field and send with the keyboard:

```java
DialogFocus.onOpen(dialog, nameField);
DialogShortcuts.submitWith(saveButton, nameField, descriptionArea);   // Enter in a field, Ctrl/Cmd+Enter in a text area
```

The button is the one that does what the dialog is for (Save, Generate, Send), never a destructive one. A dialog that
asks a model always gets the Ctrl+Enter send.

**Background work.** Never block the UI thread on a model, a GPU lock or a long query. Run it on a worker with the
request copied, change the components inside `ui.access(...)` and push with `UIPushGuard.push(ui)`
([Architecture](architecture.md#threads-and-push)). `ProgressBarDialog` shows the progress of such work
(`endWithoutResult()` for work that ends with nothing to show).

**The help assistant.** A class that implements `LLMInteract` describes what the user sees to the model of the help
assistant (`getLLMState()`, `getLLMChildren()`, `getInteraction()` for what the model may do there,
`getLLMProblems()` for what is wrong in a form). Describe only what the user can see: no secrets, no ids.

## JavaScript

UI classes do not call `executeJs`: every script the library runs in the browser is a static method of
**`JavascriptLibrary`**, with the element passed as `$0` (not `this`); a script that returns a value returns the
`PendingJavaScriptResult`. Add new scripts there. Plugins keep their own scripts.

The browser events the scripts send are prefixed `llmc-` (`llmc-shortcut`, `llmc-visibility`, `llmc-typing`,
`llmc-notification-permission`), the globals `llmc` (`__llmcLeave`, `llmcKeys`), and browser storage keys use the
application id (`<id>.<name>`).

## Styles

Prefer CSS classes over inline styles. The library's look is
`src/main/resources/META-INF/frontend/styles/platform-styles.css` (Vaadin copies it from the JAR to
`frontend/generated/jar-resources`), and its class names are the constants of **`CssStyles`**:

```java
button.addClassName(CssStyles.TEXT_SECONDARY);
```

An application's stylesheet `@import`s the library's first and adds its own rules and its own constants class. Define
a rule where it belongs (a style used by one application stays in it, one of a single plugin in the plugin's CSS,
`ExtensionHasCss`), reuse an existing class before adding one, and use Lumo variables (`var(--lumo-...)`). No
`getStyle().set(...)`, no `style='...'` in `Html` strings, except for a value computed at run time.

## Keyboard shortcuts

`ShortcutRegistry` holds the actions that can be bound to a key (`ShortcutAction`: id, name, default `KeyCombo`); the
application registers its own and plugins theirs (unregistered in `onExtensionUnload`). The user rebinds them in
`KeyBindingsEditor`; the bindings are stored per user (`KeyBindings`).
