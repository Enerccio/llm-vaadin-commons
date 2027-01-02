---
label: Architecture
icon: stack
order: 900
covers:
  - pom.xml
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/CommonTx.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/CommonTxReadOnly.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/NoTx.java
  - src/main/java/com/github/enerccio/llm/commons/bound
  - src/main/java/com/github/enerccio/llm/commons/ReadWriteRoutingDataSource.java
  - src/main/java/com/github/enerccio/llm/commons/WriteTransaction.java
  - src/main/java/com/github/enerccio/llm/commons/ui/OwnPushConnection.java
  - src/main/java/com/github/enerccio/llm/commons/ui/OwnPushConnectionFactory.java
  - src/main/java/com/github/enerccio/llm/commons/ui/PushCheck.java
  - src/main/java/com/github/enerccio/llm/commons/ui/PushCheckInitListener.java
  - src/main/java/com/github/enerccio/llm/commons/ui/UIPushGuard.java
  - src/main/java/com/github/enerccio/llm/commons/ui/UIUpdateThrottle.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/run
verified: 728e05c
---

# Architecture

An application on the library is **one Java web application**: there is no REST backend and no separate frontend.
Vaadin keeps the component tree on the server, and the components call Spring services directly. A handful of rules
follow from that design, and the rest of the library builds on them.

```mermaid
flowchart LR
    B[Browser] <-- HTTP + push --> V[Vaadin UI<br/>ui.*]
    V --> S[Spring services<br/>domain.service]
    S --> R[Repositories<br/>domain.repository]
    R --> D[(SQLite)]
    S --> M[Model servers<br/>OpenAI-compatible, extension AIs]
    P[OSGi plugins] -. decorators, registrations .-> V
    P -. services .-> S
```

## Packages

| Package | Holds |
|---|---|
| `domain.model`, `domain.security.model` | JPA entities |
| `domain.repository(.impl)` | Repositories (`Jpa*Repository`) |
| `domain.service(.impl)` | Service interfaces and their implementations |
| `domain.traits` | Annotations: transactions, extended attributes, cleanup references, commands, `@Extendable`, `@PublicAPI` |
| `domain.templates` | Handlebars prompt templates and SillyTavern macros |
| `bound` | Session and request scope: `SessionPoint`, `ApplicationPoint`, `SessionManager`, `ThreadCopyRequestAttributes`, `VaadinSessionScope` |
| `ui.*` | Vaadin components, dialogs, widgets, menus, shortcuts |
| `extensions`, `instruct` | Plugin API and the bytecode weaving of `@Extendable` classes |
| `loc` | Localization keys (`L`) and bundles |
| `api` | The HTTP API dispatcher |
| `utils`, `concurrent` | Helpers |

## Spring wiring is explicit

The context is Spring XML written by the application (see [Getting started](getting-started.md#3-spring-xml)). Services
and repositories are **beans declared in the XML**; a component scan is there for `@Component`s, not for service
implementations. A service the application does not declare does not exist, which is how it leaves out what it does not
need.

## `@Configurable` and weaving

UI classes are created with `new` (a dialog, a widget, a page), not by Spring. They are annotated `@Configurable` and
get their `@Autowired` fields by **AspectJ compile-time weaving** (`aspectj-maven-plugin`, aspect library
`spring-aspects`, and `<context:spring-configured/>` in the XML).

- The library weaves its own classes; the application weaves only its own. A class compiled by plain `javac` (an IDE
  not set to the AspectJ compiler) compiles fine, but **every injected field is `null` at run time**.
- After an incremental build the AspectJ step may skip unchanged classes and leave them unwoven: run tests with
  `mvn clean test`.
- `@Configurable(preConstruction = true)` injects before the constructor runs, for classes that use services in their
  constructor.

## Transactions

Transactions come from Spring's CGLIB proxies around the service beans (`proxy-target-class="true"`), declared with
three annotations of `domain.traits`:

| Annotation | Means | Use for |
|---|---|---|
| `@CommonTx` | `@Transactional("common")`, read-write | methods that change data |
| `@CommonTxReadOnly` | read-only | finders, searches, reports |
| `@NoTx` | `Propagation.NOT_SUPPORTED` | methods that start background work, call a model or do file I/O |

- **A self-call is not transactional.** `this.save(...)` inside a service bypasses the proxy. A service that needs its
  own transactional method from a callback injects itself (`@Autowired private FooService self`).
- **Keep transactions short.** SQLite has one writer at a time: `ReadWriteRoutingDataSource` gives a read-write
  transaction a connection that starts with the write lock (`IMMEDIATE`), so writers queue (in Java, in the `Dialect`: a virtual thread that waits inside SQLite would keep its carrier), while read-only
  transactions never wait. Never call a model, wait for a user or sleep inside a transaction. A transaction the code
  works on an entity manager outside a service (a data migration in batches) uses a `WriteTransaction`
  (`WriteTransaction.begin(transactionManager, entityManagerFactory)`, `entityManager()`, `commit()`; `close()` rolls
  back what was not committed; it joins a read-write transaction of the thread and throws inside a read-only one), never `createEntityManager()` with `getTransaction().begin()`: that transaction is not
  Spring's, so it reads from the read-only pool (its first write fails with `SQLITE_BUSY_SNAPSHOT` when another writer
  commits in between).
- **Ids belong to the transaction.** `BaseEntity.id` is a `@TransactionalId`: `TransactionalIdGenerator` draws blocks of ids
  from the entity's `_SEQ` table on the transaction's own connection and drops what is left of a block when the transaction
  ends, so a rollback takes everything back and the ids have gaps. An entity never uses `@GeneratedValue`: Hibernate's
  generator commits the connection it draws on, which here is the one of the running transaction.
- **Close every cursor before the commit.** The SQLite driver begins the next transaction (`BEGIN IMMEDIATE`) right
  after a commit, and a connection with a statement still open does not wait for the lock: when another writer holds
  it, the commit fails with `SQLITE_BUSY` although the data is saved. `getResultStream()` leaves its result set open
  until the session closes (`findFirst()` does not close it): use `setMaxResults(1).getResultList()`, or close the
  stream.
- Entities returned to the UI are **detached**: lazy associations can't be navigated afterwards; reload through the
  service.

## The current user

Services are singletons; the user is per session. The session-scoped bean `user` (a `User` behind a scoped proxy) is
injected as

```java
@Autowired
protected User currentUser;
```

and resolves against the HTTP session of the current thread. It carries the id, login and full name of the logged-in
user: load the entity for anything else (`userService.find(currentUser.getId())`), and never trust it for
`isAdmin()` (`AdminGuard` loads the user, see [Security](security.md)).

Everything a user owns is an `OwnedEntity`: use the owner-aware finders (`findAllForUser()`, `findForUser(uuid)`) and
never trust a raw id from outside. See [Entities and services](entities-and-services.md).

## Threads and push

A worker thread has no HTTP request, so `currentUser` and the other session beans can't resolve there. Copy the request
on the UI thread and enter it on the worker:

```java
RequestAttributes attributes = ThreadCopyRequestAttributes.create();          // on the UI thread

executor.submit(() -> {
    try (var _ = new ThreadCopyRequestAttributes.InRequestScope(attributes)) {
        settingService.getOrCreate(ExampleUserSetting.class);               // the user resolves
    }
});
```

The copy keeps a **copy of the session's attributes**, so the work of minutes still finds its user after the browser
was closed.

A component changed from another thread must be changed inside `ui.access(...)`, and the change sent with
`UIPushGuard.push(ui)` (the application's shell has `@Push`).

The connection those pushes go through is an `OwnPushConnection`, which Vaadin finds through `META-INF/services`
(`OwnPushConnectionFactory`). It counts as lost only when its own connection ends. Vaadin looks the page of an ended connection up by its
number, and after a restart of the server a tab from before comes back with the number of a new one: it is refused, and the new tab keeps
its updates. An application needs no code for it, and must not declare a `PushConnectionFactory` of its own.

A connection can also end without the browser being told (a computer that slept, another network, a proxy that forgot an idle connection). `PushCheck`
watches for it in every page with push (`PushCheckInitListener`, `META-INF/services`): the page asks for an answer over the connection when it is
shown again or used after a pause, when the network is back, and once a minute while it is visible. When none comes in 10 seconds the
push is switched off and on, which opens a new connection, and Vaadin sends what was missed. The questions are heard in a page that is disabled
or behind a modal window too.

Vaadin runs the queued `ui.access` tasks of a session on whichever thread unlocks it, often a worker of another
request or another user. The application declares `VaadinSessionScope` in its Spring XML
(`<bean class="com.github.enerccio.llm.commons.bound.VaadinSessionScope" />`): it replaces Spring's `session` scope,
and on a thread that holds a Vaadin session and has no request context, or the request (or a copy of it) of another browser
session, the session beans are those of the held session's HTTP session, the session of the page the task is for. An
agent's or API call's `DetachedRequestAttributes` is always used as it is: work in one that changes a page of another user
clears the request context for the task.

**Streams.** A model's answer arrives in many small pieces; changing the page for each one costs the work and the push of
the whole text so far, every time. `UIUpdateThrottle` collects them: the worker calls `update(key, change)` with every piece,
and the page runs only the latest change of each key, through `ui.access` and a push, at most every
`DEFAULT_MILLIS` (120 ms). A change shows the whole state so far. The end of the stream (completion, error, stop) calls
`flush()` first in its own `ui.access`: what waits runs before it, and nothing runs after it. `cancel()` drops what waits.
Each run reaches its page on a virtual thread of its own (the timer only says when), so a page with a slow session keeps no
other page waiting; a change that throws stops neither the changes after it nor the push, and is thrown on after them.
With a pull stream (`InferenceAsyncController`), call `continueInference()` in the callback, not inside the access, so the
model's reading does not wait for the page.

```java
UIUpdateThrottle shown = new UIUpdateThrottle(ui);

public void onChunk(InferenceAsyncController controller, ChunkType type, String chunk) {
    String soFar = append(type, chunk);                        // on the worker
    shown.update(type, () -> markdown(type).setContent(soFar));
    controller.continueInference();
}

public void onCompletion() {
    ui.access(() -> {
        shown.flush();
        finished();
        UIPushGuard.push(ui);
    });
}
```

## Runs and jobs

Long work is tracked twice, in memory:

- **`Runs`** (`domain.service.run`): what runs now and what it **holds**. A run holds objects in a mode, and the
  repositories' base `delete` asks `Runs.check`, so an object can't be pulled from under the work that uses it. A
  hold ends with its run (`Run.end()` in a `finally`). The application tells it its objects with a `RunScope`
  (`Runs.setScope`): which objects are containers (a document) and parts, the container of an object, its title and
  `containerType()`, the entity class that names the container column of the jobs page. A run works on a container
  (`Builder.container(entity)`, `Run.getContainerId()` / `getContainerName()`, `Runs.ofContainer(id)`), the window of
  a container is `Runs.CONTAINER_WINDOW`.
  A run with steps can be **paused**: `Builder.pausable(timeout)` makes it so, `Run.pause()` / `resume()` are the
  **Pause** / **Resume** of the panel of the runs (`RunCorner`), and its work calls `Run.awaitResume()` between two steps:
  while the run is paused the step in hand finishes and the next one waits there until Resume, Stop, the end of the run or
  the timeout (read from the supplier each time it holds; zero or less waits until Resume). `isPaused()` is the user's
  pause, `isHolding()` / `getResumesAt()` that the work waits now and until when. `Builder.pausedWith(other)` makes a run
  hold also while another is paused (a run that the other waits for); its Resume, and its timeout, end the pause of both.
  `Run.stop()` opens the gate: of the run, of its parts that have no stop of their own (once the stop of the run has
  run, so that their work sees it) and of the runs paused with it.
- **`Jobs`** (`domain.service.job`): every request to a model is a call of the job of its thread; ended jobs are
  written with their calls (`JobService`) for the administrators' job log, and `JobsView` shows the running ones.

`Runs`, `Jobs`, the listeners of `InferenceSession` and `StaleSaves` keep their state in static fields, which the beans
fill at startup (`Runs.setScope`, `Jobs.setOwnerResolver`, the sinks and listeners). A static belongs to its
classloader: the library is in the WAR's `WEB-INF/lib`, and the servlet container (Jetty, Tomcat) gives each webapp its
own classloader, the desktop app runs the one WAR in an embedded Jetty in a JVM of its own. So the state is the
application's. Only several Spring contexts in one classloader share it, which happens in the tests: there the last
`setScope` / `setOwnerResolver` wins and a listener is added once (`JobServiceImpl` checks for `JobRecorder`). Never put
the library on the server's own classpath (Jetty's `lib/ext`, Tomcat's `lib`): two applications would share it.

## Sessions

`SessionManager` tracks every HTTP session (fed by `SessionTrackingListener`), binds the logged-in user to it and
closes UIs that stopped sending heartbeats; a session whose pages are all closed is ended once it stays so for 30
seconds (`setPageGrace`: a reload closes the page before it opens the new one; `SessionWatcherTest` runs the watcher on a
session whose tab was closed). `SessionPoint` (session scope, subclassed by the application) holds the
session's state: the language, the workspace, problems, the data of extensions. `ApplicationPoint` is its
application-wide counterpart.

## Plugins

Plugins are OSGi bundles in `~/.<id>/extensions`, loaded at start by `OsgiService`. They reach the application through
registration points (`InferenceServices.registerExtensionFactory`, `CommandService`, `CssRegistry`, ...) and through
decorators on the methods of `@Extendable` classes. See [Extensions](extensions/index.md).
