---
label: GPU locks
icon: server
order: 700
covers:
  - src/main/java/com/github/enerccio/llm/commons/domain/service/GpuService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/gpu
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/GpuServiceImpl.java
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/Gpu.java
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/GpuLock.java
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/GpuStep.java
  - src/main/java/com/github/enerccio/llm/commons/ui/widgets/GpuLockSelect.java
  - src/main/java/com/github/enerccio/llm/commons/ui/workspace/parts/admin/GpuPanel.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/inference/GatedInferenceService.java
verified: f7d28c5
---

# GPU locks

A graphics card that holds one model at a time (the language model, an image server, a speech server) is shared through `GpuService`.
The administrator sets it up in the GPU panel of the administration (`GpuPanel`); an AI or a backend of a plugin names a **lock** and
takes it for every job.

## The model

Three entities of the installation (`BaseEntity`, not owned by a user), changed only by an administrator
(`AdminGuard`):

| Entity | Table | |
|---|---|---|
| `Gpu` | `gpus` | A name, `usedOutside`, and the card arbiter: `arbiterUrl` (blank: none) and `arbiterToken` (`EncryptedStringConverter`). What it is loaded with is known only in memory. |
| `GpuStep` | `gpu_steps` | An HTTP request: `url`, `method`, `headers` (`EncryptedStringConverter`), `body`, `timeoutSeconds` (0: 60, at most 600), `waitSeconds` (at most 300). Shared by locks. |
| `GpuLock` | `gpu_locks` | `name`, `gpu`, `maxConcurrent` (0: no limit), `cardModels` / `cardContainers` (what the card must hold on a GPU with a card arbiter, names separated by commas or lines, variables allowed) and the ordered `acquireSteps` / `releaseSteps` / `alwaysSteps` (`@ManyToMany` + `@OrderColumn`, tables `gpu_lock_acquire_steps`, `gpu_lock_release_steps` and `gpu_lock_always_steps`). |

Deletes are hard: a GPU takes its locks with it, a step is taken out of the locks first. A uuid that names no lock any more means *no lock*.

An application creates the columns of the card arbiter with a migration (Marginalia's `V34__gpu_card_arbiter.sql`, the test schema's
`V5__gpu_card_arbiter.sql`): `gpus.arbiter_url varchar(2000)`, `gpus.arbiter_token clob`, `gpu_locks.card_models varchar(2000)` and
`gpu_locks.card_containers varchar(2000)`, all nullable.

## The turns

`GpuArbiter` (`domain.service.gpu`, no Spring and no database, tested on its own by `GpuArbiterTest`) keeps one state per GPU: the
loaded lock (null: unknown), the jobs that hold it, whether steps run, and a FIFO queue. `GpuServiceImpl` gives it the locks through a
resolver over an in-memory snapshot of the entities (read in a read-only transaction, dropped after every change; a read that a
change overtook is not kept). A switch or the steps before a job that end with an `Error` (not only an exception) still free the turn
and fail the job.

- A job of the **loaded lock** joins at once while `maxConcurrent` allows and nobody waits ahead of it. No step runs, except the lock's
  **always steps** (`LockDef.always`, `eachJob()`), which run before every job of it (`recheck`, on a virtual thread, its place already counted;
  a failure fails the job and leaves the GPU unknown).
- A job of **another lock** waits until the holders are gone. The switch runs on a virtual thread of its own: the release steps of the
  loaded lock (`GpuStepRunner.runAllRegardless`, all of them), then the always and the acquire steps of the new one (`onSwitch()`, `runAll`, the first failure stops).
  A failed acquire leaves the GPU unknown and fails the job; a failed release fails the job and keeps the old lock loaded (the card may be
  full, nothing is started on it).
- Closing a lease runs **no** step: the GPU stays loaded (sticky). There is no timeout.
- A GPU **used outside** the application (`LockDef.acquireEachJob`, from `Gpu.usedOutside`) never trusts that state: a job of the loaded lock runs
  its always and acquire steps first (`recheck`); a failure fails the job and leaves the GPU unknown.
- The queue is fair: once a job waits for a switch, jobs of the loaded lock queue behind it.
- `unload(gpu)` queues like a job, runs the release steps and leaves the GPU unknown whatever they answered.
- `GpuLease.reload()` runs the release, the always and the acquire steps of the held lock again (a server that died in the middle of a long job).

## Sharing the card with other programs: the card arbiter

The turns above order the jobs of one application. Two applications (or an application and a script) that share a card each keep their own
state, so one's unload can hit the other's running job. A GPU with a **card arbiter** (`Gpu.arbiterUrl`) hands the decision to
`tools/gpu-control`'s `/gpu/lease` (in Marginalia's repository; its README has the protocol): a WebSocket on which the open connection is
the lease, one holder at a time, FIFO, and gpu-control switches the card itself.

- `GpuServiceImpl` puts a `CardArbiterEndpoint` (address, token, owner = `BuildInfo.getId()`) and a `CardNeed` (`CardNeed.parse(cardModels,
  cardContainers)`) into every `LockDef` of such a GPU, and `acquireEachJob` is off (the lease says what the card holds; `usedOutside` is not needed).
- A **switch** to a lock with a card (`switchSteps`): the release steps of the old lock, then the old lease goes back (`release`, whatever the
  steps answered: the arbiter frees the card itself), then `takeCard`: connect when no connection to that arbiter is open
  (`CardLeaseClient.connect`, one connection per GPU, kept between switches), ask with the need filled with the job's variables
  (`CardNeed.with`) and wait for `granted` (the job's cancel gives the place up), then the always and acquire steps as before. A failed grant
  or an unreachable arbiter fails the job and leaves the GPU unknown; a failed grant and failed acquire steps give the card back
  (`release`).
- A job of the **loaded lock** joins only while the card is held for it (`holdsCard`): the connection is open, to the same arbiter, not asked
  back, and the job's filled need equals the granted one (`State.loadedNeed`); otherwise it is a switch (to the same lock: release, ask again).
- `release_requested` (`CardLeaseClient.Listener.releaseRequested`): no new job of the loaded lock is admitted; when the last one ends and
  nothing of this GPU waits, `letGoIfAsked` runs the release steps and gives the card back (an unload on its own), else the next job's switch
  does. A closed connection (`closed`) is the same, plus the connection is dropped; the next switch connects again.
- A GPU whose definition names no arbiter any more, or another one, or that is deleted (`saveGpu` / `deleteGpu` call
  `GpuArbiter.cardArbiterIs(gpu, endpoint)` after the commit): a connection that holds nothing is closed at once; a card held over it is
  asked back as above, and the connection is closed after the release. A switch to a lock without an arbiter closes the connection too.
- `queued` names the holder: `GpuStatus.cardHolder` while the GPU waits (shown in the GPU panel).
- `unload(gpu)` gives the card back too. A failure of the always steps of a job of a card lock does not unload it at once (other jobs may run on
  the card): it is asked back, so it lets go when idle.

`WebSocketCardLeaseClient` is the client (`java.net.http.WebSocket`, `X-Control-Token`, JSON text messages; `http(s)://` becomes `ws(s)://`
and an address without a path gets `/gpu/lease`). It answers gpu-control's pings by itself and takes a connection that heard nothing for 90
seconds as lost. An acquire that is cancelled closes its connection (the messages name no request, so the next acquire connects again and
no answer on its way meets it). `CardLeaseArbiterTest` drives the arbiter with a fake client, `WebSocketCardLeaseClientTest` the client
against a WebSocket server of the test.

## Variables

A step names variables of the job as `{{name}}` (filters `strip:prefix`, `last`, `json`, `url`, chained with `|`; an unknown filter is
ignored with a warning, a missing variable is empty) in its name, address, headers and body: `GpuStepRunner.Step.with(variables)` fills
them. A value can't change the request around it (a model id comes from any user who may create an AI): control characters are removed
in the name, the address and the headers (a line break would add a header); in the address everything but letters, digits and
`-._~/:@` is percent-encoded unless `url` did it; in a JSON body (its `Content-Type` says JSON, or there is none) the value is escaped
for a JSON string unless `json` did it; another body gets it as it is. The caller passes them with `acquire(lock, variables, cancelled)` / `acquireAsync(lock, variables, position)` (the old signatures pass
none); the arbiter adds `lock` (the lock's name). `GpuService.model(id)` makes the map of `{{model}}` (`GpuService.VAR_MODEL`): an
`OpenAICompatible` AI passes its model id (`GatedInferenceService`), a plugin the model of its backend. `GpuService.textModel(id)` adds `{{text_model}}` (`VAR_TEXT_MODEL`) next to it: only the text job
(`GatedInferenceService`) passes it. The arbiter keeps `State.lastTextModel` per lock uuid, in memory: when a job is *taken* (`take`, under the
monitor of the GPU, before any of its steps run) a non-blank `text_model` becomes the lock's value, and every job gets it as
`{{last_text_model}}` (`VAR_LAST_TEXT_MODEL`; a value the caller passes is replaced), so a text job's own steps see its model and a job
of another kind keeps it; empty before the first text job of the lock and after a start. The acquire and always steps are filled with the job's variables; the release steps with the ones of the
last job of the loaded lock (`State.loadedVariables`), also for `unload`; `reload()` with the variables of the held job; `testStep` with none.

## Using it from a plugin

```java
@Autowired
private GpuService gpuService;

// in the settings form of a backend (hidden when no lock exists)
GpuLockSelect gpuLock = new GpuLockSelect();
gpuLock.setLockUuid(config.getGpuLock());
...
if (gpuLock.isVisible()) {
    config.setGpuLock(gpuLock.getLockUuid());
}

// around one job, on a worker thread
try (GpuLease lease = gpuService.acquire(config.getGpuLock(), GpuService.model(config.getModel()), cancel::isCancelled)) {   // blank or unknown uuid: GpuLease.NONE at once
    runMyHooks();
    backend.work();
} catch (GpuException e) {
    // a step failed, or e.isCancelled()
}
```

`GpuLockSelect` reads the locks again in `setLockUuid` and when it is attached (`reload()` does it by hand), so a form built once per page
shows the locks the administrator added later; call `setLockUuid` every time the form shows a backend. On attach it changes nothing
while the locks are the same (resetting the items would fire value changes, which the settings page counts as unsaved edits).

`acquireAsync(lockUuid, position)` is the non-blocking form (a `CompletableFuture<GpuLease>`, cancelling it leaves the queue; `position`
hears how many jobs are ahead). `lockChoices()` / `lockChoice(uuid)` give every user the names for a picker, without steps or secrets.

Hold the lease for **one job** (an image, a batch), not for a window: a window left open must not keep the card. A plugin that restarts a
dead server in the middle of a job calls `reload()`.

## The language model

`AI.gpuLock` is an `@ExtendedAttribute` (no migration) set in the general settings of the `AIDialog`. `GatedInferenceService` composes the
lease with the connection of the AI (`AIGate`): the connection first (a request never holds the GPU while it waits for a connection), then
`acquireAsync` of the lock; one permit gives back both. It is given back with the connection while a function the model called runs, so a
function that asks the same model does not wait for itself, and taken again for the next round. A failed acquire ends the request with
`onError` before anything is sent. A request of an AI with a lock that runs without it is logged as a WARN: the lock is gone or its GPU was deleted
(`GpuArbiter.acquireAsync`), or there is no `GpuService` (`GatedInferenceService`) or no `AIGate` (`InferenceServicesImpl.forAI`); at
DEBUG `GatedInferenceService` names the lock each request takes. Counting tokens takes no lock: `TokenizerServiceImpl.countTokens` of an AI with a lock counts with the
local estimate unless `GpuService.holds(lock)` (the GPU is loaded with the lock, no switch runs and, with a card arbiter, the lease is held
and not asked back), since a server tokenizer would make the server load the model outside the lock. The first count after a switch is
therefore an estimate; the counts while the lock stays loaded are the server's.
