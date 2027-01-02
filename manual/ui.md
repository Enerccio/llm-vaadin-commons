---
label: User interface
icon: browser
order: 560
covers:
  - src/main/java/com/github/enerccio/llm/commons/ui
  - src/main/java/com/github/enerccio/llm/commons/CssStyles.java
  - src/main/resources/META-INF/frontend
verified: d96f6d5
---

# User interface

The UI is Vaadin Flow: components live on the server, the browser renders Vaadin's web components (Lumo theme). There
is almost no hand-written frontend code: one stylesheet, the connectors of a few [custom components](custom-components.md)
and the scripts of `JavascriptLibrary`.

## Building blocks

| Package | |
|---|---|
| `ui.main` | `LoginCheckRoute` (pages that log in), `JobsView`, `ApiServlet`, `HealthServlet`, `CssRegistry` |
| `ui.dialogs` | `ConfirmDialog`, `TextInputDialog`, `ListSelectDialog`, `ErrorDialog`, `ProgressBarDialog`, `CommandProgressDialog`, `PromptViewerDialog`, and the dialogs of the library's entities: `AIDialog`, `ProtocolDialog`, `UserDialog`, `AILimitsDialog`, `UsageDialog`, `GpuDialog`, `GpuLockDialog`, `GpuStepDialog`, `ToolSelectionDialog`, `ExtensionLogDialog`, the permissions dialog |
| `ui.workspace.parts.admin` | Panels of an administration page: database backups, GPUs, jobs, ... |
| `ui.navigation` | `PageHistory`, the browser's Back and Forward ([Back and Forward](#back-and-forward)) |
| `ui.widgets` | `Notification`, `DialogFocus`, `DialogShortcuts`, `TabDock`, `FloatingWindow`, `HostWindow`, `ScrollPanel`, `ResizableTextArea`, `TagMultiComboBox`, `ModelProtocolPicker`, `GpuLockSelect`, `ToolSelectionButton`, `TemplateHints`, `TrashGrid`, `WordDiffView`, `WorkspaceBrowser`, `LanguageSelector`, `ThemeSwitch`, `UserExtensionAccordion`, `InferenceScopeActionBar` ([Places in the UI](extensions/index.md#places-in-the-ui)), `ChartJs`, `GraphView`, `MarkdownEditor`, ... |
| `ui.components` | `CommandBar` and its result views, `TagsView`, `ApiKeysView`, `RunCorner` (the panel of the runs), `InvalidExtensionsWarning`, `BuildInfoFooter`, `TreantTree` |
| `ui.menu`, `ui.shortcuts` | Menus filled from a registry ([Menus](#menus): `MenuRegistry`, `MenuItemDefinition`, `MenuGroup`, `MenuPath`, `MenuPosition`, `BuiltMenu`), key bindings (`ShortcutRegistry`, `KeyBindingsEditor`) |
| `ui.notifications` | The settings of the desktop notifications ([Notifications](extensions/notifications.md)) |

`WorkspaceBrowser` shows the files of a `VirtualFileSystem` (an agent's workspace); its `Source` opens them for each
look, and may add its own buttons to each row (`actions`), for a mark the application keeps on a file. The user can
create folders, upload files and write a new text file (`NewTextFileDialog`, over `VirtualFileSystem.createText`), all
within the rules of names and the limits of the file system; nothing that exists is replaced, and nothing can be
changed while the `busy` supplier says so.

Most of them are `@Configurable` (created with `new`, services injected) and many are `@Extendable`, so plugins can
decorate them ([Extendable hooks](extensions/extendable.md)).

## Conventions

**Texts** come from `Localization` (`loc.getValue(L.X)`), never literals, and are looked up when shown: the language
is the session's ([Localization](localization.md)).

**Notifications.** `Notification.success(message)` / `error(message)` escape the message; pass `htmlEscape = false`
only for markup the code wrote itself, never for text a user, a model or a server gave. An error stays until the user closes it,
also above a modal window that opens later.

**Dialogs that take input** put the cursor into their first field and send with the keyboard:

```java
DialogFocus.onOpen(dialog, nameField);
DialogShortcuts.submitWith(saveButton, nameField, descriptionArea);   // Enter in a field, Ctrl/Cmd+Enter in a text area; nothing once the dialog is closed
DialogShortcuts.submitWith(generateButton, () -> running, promptArea); // a button that turns into Stop: the key does nothing while it runs
```

The button is the one that does what the dialog is for (Save, Generate, Send), never a destructive one. A dialog that
asks a model always gets the Ctrl+Enter send.

`submitWith` also disables the button when its dialog closes and enables it again when the browser tells that it has
closed the dialog, or when the dialog opens before that (a button disabled before stays disabled). A closed dialog stays
in the UI until the browser has closed it, so a double click would otherwise reach the listener twice and save or create
twice. A dialog that stays open (a required field was empty) keeps the button enabled. A dialog that is used again may
disable the button before it opens (`save.setEnabled(false); dialog.open();`): it stays disabled. `submitWith(button)`
without fields gives only this guard, for a dialog with no field to send from.

**Background work.** Never block the UI thread on a model, a GPU lock or a long query. Run it on a worker with the
request copied, change the components inside `ui.access(...)` and push with `UIPushGuard.push(ui)`
([Architecture](architecture.md#threads-and-push)). Show what a model streams through `UIUpdateThrottle`, not once per
piece. `ProgressBarDialog` shows the progress of such work
(`endWithoutResult()` for work that ends with nothing to show).

**The help assistant.** A class that implements `LLMInteract` describes what the user sees to the model of the help
assistant (`getLLMState()`, `getLLMChildren()`, `getInteraction()` for what the model may do there,
`getLLMProblems()` for what is wrong in a form). Describe only what the user can see: no secrets, no ids.

## Prompts and requests

**`PromptViewerDialog<T>`** shows texts sent to or received from a model, read only: a list of items (a history) with the
text of the one selected, or a single item. What it shows is a **`PromptDescriptor<T>`**: the title, the columns of the
list (`column(header, fn)`, `growColumn` for the one that takes the room; none for a single item), the sections
(`section(name, fn)`, one text area each, tabs when there are several; `stableSection` for a text that never changes,
computed once per item), the tab selected at first (`selected(i)`) and the text of an empty list (`emptyText`).

```java
PromptDescriptor<Entry> descriptor = PromptDescriptor.<Entry>titled("History")
        .column("Date", e -> dates.format(e.at()))
        .growColumn("Model", Entry::model)
        .stableSection("Request", Entry::request)
        .section("Response", Entry::answer)
        .selected(1);
PromptViewerDialog<Entry> dialog = new PromptViewerDialog<>(descriptor, store::entries);
dialog.getFooter().add(new Button("Close", e -> dialog.close()));
dialog.open();
```

The footer is the caller's. `refresh()` reads the items again (the selection stays); `refreshFromAnyThread()` does it
from a worker (an answer that streams). It is draggable, resizable and modal; a subclass changes what it needs (a
question that must be answered turns off `setCloseOnEsc`).

## Back and Forward

An application is one route whose workspace changes in place, which the browser does not see. `PageHistory`
(`ui.navigation`) makes the places of the workspace, and its open dialogs, steps of the browser's history.

```java
class MyWorkspace implements BaseWorkspace, PageHistory.View {
    public Map<String, String> location() { ... }                        // {view=items, item=<uuid>}; empty where the page starts
    public void show(Map<String, String> location) { ... }               // goes there; the user can edit the address: check it
    public void leave(Map<String, String> target, Runnable then) { ... } // unsaved changes: ask, run then to leave
}

PageHistory.of(ui).start(workspace, component);        // after the login, once the page is built
PageHistory.changed(PageHistory.Change.OPEN);          // the user picked a tab, opened an item: a new step
PageHistory.changed(PageHistory.Change.BACK);          // the page's own arrow to the list: the browser goes back when it came from there
PageHistory.changed(PageHistory.Change.REPLACE);       // a new item was saved and has its id: the same step, another address
```

- `changed` is called after the change or before it: the address is read once, before the response is sent, and several calls in
  one request are one step. While `show` runs they count for nothing.
- Two neighbouring places must have different addresses. The parameter `dialog` is the history's own (how many dialogs are open).
- **Dialogs** need no code. Back closes the top modal `Dialog` as Esc does: `setCloseOnEsc(false)` keeps it open, an
  `addDialogCloseActionListener` is called instead. A dialog closed by its button takes its step with it. Forward does not open a
  dialog again. A modeless window (`FloatingWindow` on the desktop) stands beside the views and is no step.
- While the component given to `start` is not attached (another route is shown), the history does nothing: the browser's
  moves are the router's, and neither `changed` nor a dialog makes or changes a step.
- `leave` may open a dialog: when it closes and `then` did not run, the page stays and the browser goes to its step again.
- `show` runs before the first response, when the page was opened with an address. What else the address asks for is read in
  `ui.beforeClientResponse` from `ui.getActiveViewLocation()`: a page that logs in by itself is built before the router knows it.

## JavaScript

UI classes do not call `executeJs`: every script the library runs in the browser is a static method of
**`JavascriptLibrary`**, with the element passed as `$0` (not `this`); a script that returns a value returns the
`PendingJavaScriptResult`. Add new scripts there. Plugins keep their own scripts.

Keyboard moves that must not wait for the server happen in the browser: `enterMovesToNextRow(element, rowSelector,
fieldSelector)` makes Enter in a field of a form laid out in rows focus the first field of the next row (its text
selected), so typing right after Enter lands in it.

A listener on `document` or `window` must not close over an element: it lives as long as the page and would keep the
element, and the whole closed window around it, in memory. Register it with `window.llmcOnPage(target, type, el, method,
capture)` (the constant `PAGE_LISTENER`; it calls `el[method](event)` while the element is in the page, holds it weakly
and is removed once it is gone), and make a page wide helper (`window.llmcKeyCombo`) with `new Function`: any function
made inside a script shares the scope of the script's other functions, the element too.

The browser events the scripts send are prefixed `llmc-` (`llmc-shortcut`, `llmc-visibility`, `llmc-typing`,
`llmc-notification-permission`, `llmc-dialogs`), the globals `llmc` (`__llmcLeave`, `llmcKeys`), and browser storage keys use the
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

## Menus

A **`MenuRegistry<K, H, T, I>`** holds the items of the menus of an editor that the application and its extensions fill. `K` is
an enum of the application, one constant per menu (the menu of the editor, the menu of a row, the right click menu of its
text...), `H` the host the items act on (the editor), `T` the target of a menu of one of its items (a row; null in a menu
of the host), `I` the application's subclass of **`MenuItemDefinition`**, whose builder methods return it. Items and groups
are named by plain string keys: the application keeps its own keys in a class of its own, where its extensions find them, and
an extension prefixes its keys with its name.

```java
public enum DocumentMenu { TOOLS, ROW }

public final class DocumentMenuItem extends MenuItemDefinition<DocumentMenu, DocumentEditor, Row, DocumentMenuItem> {
    private DocumentMenuItem(String key, DocumentMenu kind, Function<Localization, String> label,
                             Consumer<DocumentEditor> hostAction, BiConsumer<DocumentEditor, Row> rowAction) {
        super(key, kind, label, hostAction, rowAction);
    }
    public static DocumentMenuItem tools(String key, LocalizationKey label, Consumer<DocumentEditor> action) {
        return new DocumentMenuItem(key, DocumentMenu.TOOLS, loc -> loc.getValue(label), action, null);
    }
    public static DocumentMenuItem row(String key, LocalizationKey label, BiConsumer<DocumentEditor, Row> action) {
        return new DocumentMenuItem(key, DocumentMenu.ROW, loc -> loc.getValue(label), null, action);
    }
    @Override protected DocumentMenuItem self() { return this; }
}

public class DocumentMenuRegistry extends MenuRegistry<DocumentMenu, DocumentEditor, Row, DocumentMenuItem>
        implements InitializingBean {
    @Override public void afterPropertiesSet() {
        group("app", DocumentMenu.TOOLS, "export", AppL.LABEL_EXPORT);                 // the application's keys
        register("app", DocumentMenuItem.tools("tools.print", AppL.LABEL_PRINT, DocumentEditor::print).path("export"));
    }
}
```

An item has a key, a label, an action, and when it is shown (`visibleWhen`, `enabledWhen`, `checkedWhen`, asked every
time its menu opens), a `contextLabel`, an `icon`, a `path` (the groups it is in, `/` separated, made when a menu is built and
shared by everyone who names them; `group(owner, kind, path, label)` gives one a text, an icon and a place), a `position`
(`MenuPosition.first()`, `last()`, `index(i)`, `before(id)`, `after(id)`), `separatorAfter`, a `parent` (an item of the
sub menu of another item), `choices` (a sub menu worked out each time) and `phone(false)` for the desktop only. An item
with an action is also a `ShortcutAction` (id `menu.<key>`, or `actionId(...)`; `defaultKey(...)`), listed in the key
bindings the moment it is registered.

`register(owner, item)` and `group(...)` take the owner (an extension's symbolic name); the registry is an
`ExtensionRegistrations`, so `unregisterAll(owner)` takes an unloaded extension's items away, and an item that is gone does
nothing in the menus already built with it. The editor asks `definition(kind, phone, bindings)` for the tree of a menu as it is
now and builds it into a `ContextMenu` or the sub menu of a menu bar item, `build(menu, loc, host, () -> target)`; the
`BuiltMenu` finds an item by key (`get(key)`) and works out the texts, the visibility, the state and the keys again on
`refresh()`. `refresh(definition)` with a new definition also gives the menu the items that are registered now: call it when the
menu opens, and for a menu that is always in the page, such as the sub menu of a menu bar item, pass it to
`onChange(component, refresh)`, which runs it in the page whenever an extension registers or unregisters something. `children(kind, path)` and `positionOf(kind, id)` tell an extension where things
are now.

## Keyboard shortcuts

`ShortcutRegistry` holds the actions that can be bound to a key (`ShortcutAction`: id, name, default `KeyCombo`); the
platform's own are the tabs of the dock (`ShortcutActions.DOCK_NEXT_TAB`, `DOCK_PREVIOUS_TAB`), the application registers
its own when it starts (a bean's init method) and plugins theirs (unregistered in `onExtensionUnload`). The user rebinds them in
`KeyBindingsEditor`; the bindings are stored per user (`KeyBindings`).
