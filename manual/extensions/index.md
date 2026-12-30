---
label: Extensions
icon: plug
order: 650
expanded: true
covers:
  - src/main/java/com/github/enerccio/llm/commons/extensions
  - src/main/java/com/github/enerccio/llm/commons/domain/service/OsgiService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/OsgiServiceImpl.java
  - src/main/java/com/github/enerccio/llm/commons/extensions/ExtensionService.java
  - src/main/java/com/github/enerccio/llm/commons/ui/main/CssRegistry.java
  - src/main/java/com/github/enerccio/llm/commons/ui/components/InvalidExtensionsWarning.java
verified: 728e05c
---

# Extensions

An application on the library can be extended at run time by **plugins**: OSGi bundles (Apache Felix) in the
`extensions` folder of its data folder (`~/.<id>/extensions`), installed by an administrator. A plugin reaches the
application in two ways:

- **registrations**: it registers objects with services of the application (an AI provider, tools for the model,
  commands, notification sources, CSS, languages) and takes them back when it is unloaded;
- **decorators**: it runs code before and after the methods of the `@Extendable` classes, reading and changing their
  arguments, locals, fields and return values. See [Extendable hooks](extendable.md).

| Page | |
|---|---|
| [Extendable hooks](extendable.md) | `@Extendable`, `@PublicAPI`, decorators, the weaving, the verification before loading |
| [AI providers](ai-providers.md) | A model API from a plugin |
| [Notifications](notifications.md) | Desktop notifications of the browser, sources of plugins |

## A plugin

A plugin is a Maven project with `bundle` packaging (`maven-bundle-plugin`). Everything the application has is
`provided`, the library included: the framework boot-delegates to the application's class loader
(`org.osgi.framework.bootdelegation=*`), so the bundle uses exactly the classes of the running application, and
`Import-Package` lists only its own package negated (`!com.example.myplugin.*`) to generate no imports. Use
`aspectj-maven-plugin` with `spring-aspects` so that `@Configurable` classes of the plugin are injected from the
application's context.

The activator registers one `ApplicationExtension` as an OSGi service:

```java
public class MyActivator implements BundleActivator {
    private ServiceRegistration<ApplicationExtension> registration;

    public void start(BundleContext context) {
        registration = context.registerService(ApplicationExtension.class, new MyExtension(), null);
    }

    public void stop(BundleContext context) {
        if (registration != null) {
            registration.unregister();
        }
    }
}
```

```java
@Configurable
public class MyExtension implements ApplicationExtension {
    @Autowired
    private ToolService toolService;
    private Logger log;

    public void onExtensionLoad(Bundle bundle, OsgiService osgi, ExtensionService extensions) {
        log = osgi.createLogger(bundle);
        // register decorators, providers, listeners - no UI exists at this moment
    }

    public void onExtensionUnload(Bundle bundle, OsgiService osgi, ExtensionService extensions) {
        // undo every registration, remove added components, stop background work
    }
}
```

- `onExtensionLoad` runs without a UI (at start); throw on a failure: the exception is logged, `onExtensionUnload`
  undoes what was registered and the bundle is stopped. Other plugins load normally.
- `onExtensionUnload` must undo **everything**: a decorator left registered keeps running from a bundle that is gone.
  The registries that implement `ExtensionRegistrations` (`ToolService`, `NotificationService`, and the application's
  own) are cleaned for the bundle's symbolic name automatically after it.
- Any bean of the application can be injected into a `@Configurable` class of the plugin.

Optional interfaces of the extension class: `ExtensionHasCss` (a stylesheet put into every page by `CssRegistry` and
removed on unload) and `ExtensionHasLocalization` (languages: `getLocalizationBundles()` with the library's `L` texts
and the formats, `getTextBundles()` with the texts of the application's own key enums; see
[Localization](../localization.md)).

## Places in the UI

A plugin that should work in any application does not decorate the application's screens: the library has registries
of places the application shows, so the plugin names no class of the application. Both are beans (the application
declares them) and `ExtensionRegistrations`, so what a bundle registered goes with it when it is unloaded; an entry with
the same key replaces the old one and keeps its place.

- **`UserExtensionContainer`**: panels of the user's settings. A `Panel(key, title, content)` gives the title (looked up
  in the session's language) and a supplier of a new component for every screen that shows it. The application puts a
  `UserExtensionAccordion` where its settings are; it shows the panels while it is attached and follows the registry
  (closed by default; panels another code added to the accordion are left alone).
- **`InferenceScopeActions`**: buttons next to a run of a kind of inference (the kinds of `InferenceSession`, for example
  `InferenceSession.AGENT`, with the scope a request carries, the id of the run). An `Action(key, kinds, label, icon,
  run)` is shown for its kinds; `run` gets the `InferenceScope(kind, scope)` on screen at the click. The application
  puts an `InferenceScopeActionBar(kind, scope supplier, iconsOnly)` where it shows such a run; the bar hides itself
  while it has no button.
- **`ModelReplacers`**: what an extension that stores a model does when the user [replaces a model](../models.md#replacing-a-model). A
  `Replacer(key, label, action)`; the action gets a `ModelReplacement` with the old and the new `AI`, changes what the
  extension stores for the current user (`replaceIn(json, fields)` replaces the uuids and ids in a JSON tree, `matches` compares
  one value), saves it without a new date and returns how many references it replaced. It runs in the transaction of the whole
  replacement: an exception takes back all of it.

```java
userExtensions.register(bundle.getSymbolicName(),
        new UserExtensionContainer.Panel("my-plugin.settings", loc -> T.localized(MY_PLUGIN), this::createPanel));
scopeActions.register(bundle.getSymbolicName(), new InferenceScopeActions.Action("my-plugin.agent",
        Set.of(InferenceSession.AGENT), loc -> T.localized(SHOW), Solid.CLOCK_ROTATE_LEFT::create,
        scope -> openDialog(scope.scope())));
// onExtensionUnload: userExtensions.unregister("my-plugin.settings"); scopeActions.unregister("my-plugin.agent");
```

An application adds registries of its own places the same way, by extending `KeyedExtensionRegistry<T>` (register,
unregister, `getEntries`, `addListener` returning a `Registration`; listeners are told on the thread of the change, so
a component changes itself in `UIUtils.accessComponent`).

## Lifecycle

`OsgiServiceImpl` starts Felix when the root context is refreshed (its storage is wiped on every start, so the JARs are
read fresh), installs every `*.jar` of the folder and starts them one by one:

- **Verification.** Before a bundle starts, the decorators it registers are checked against the running application
  (`ExtensionService.verifyExtension`): a method, argument, local or field it names that does not exist makes it
  **invalid**: it stays installed, is not started, and its report is kept (`<jar>.invalid`). A bundle that fails later
  with a `LinkageError` (built for another version) is marked invalid too. Invalid extensions are listed by
  `getInvalidExtensions()` and shown by `InvalidExtensionsWarning`. A plugin never stops the application from
  starting.
- **Several versions** of one symbolic name: only the newest starts, the others move to `extensions/old-versions`.
- **Install, update, unload** (`installPackage`, `uninstallPackage`, administrators only): an upload of a bundle that
  is installed replaces it, and the old one is put back when the new one fails.
- **Stop / start** (`stopExtension`, `startExtension`): a `<jar>.STOPPED` flag next to the JAR keeps the bundle
  installed but not started, across restarts.
- **Shutdown** unloads every extension the same way.

`OsgiService.addExtensionListener` reports single extensions loaded and unloaded (held weakly);
`getLoadedExtensions()` lists them.

## Logging

Plugins do not use `LoggerFactory`. `OsgiService.createLogger(bundle)` returns an `org.slf4j.Logger` that writes
`<jar name>.log` in the extensions folder (rotated at 2 MB, deleted with the extension) and chains to the application's
log as `extension.<name>`. Administrators read it through `readLog` / `clearLog` (the extension log dialog).

## Class loading

With boot delegation every class a bundle asks for is looked up in the application first. A plugin therefore can't
replace a library of the application or use another version of it; libraries the application lacks are embedded in
the bundle. Plugins do not import each other: they cooperate through the application's registries (`ToolService`, GPU
locks) or find another plugin among `getLoadedExtensions()` by the name of its class and call it by reflection.

Only the application's classes are instrumented: the class names passed to `registerDecorator` are the application's
(or the library's), never the plugin's own.
