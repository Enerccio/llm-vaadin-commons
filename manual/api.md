---
label: HTTP API
icon: globe
order: 450
covers:
  - src/main/java/com/github/enerccio/llm/commons/api
  - src/main/java/com/github/enerccio/llm/commons/ui/main/ApiServlet.java
  - src/main/java/com/github/enerccio/llm/commons/bound/ApiRequestAttributes.java
  - src/main/java/com/github/enerccio/llm/commons/bound/DetachedRequestAttributes.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/service/ApiKeyService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/service/impl/ApiKeyServiceImpl.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/model/ApiKey.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/model/ApiScope.java
  - src/main/java/com/github/enerccio/llm/commons/ui/components/ApiKeysView.java
verified: e292d81
---

# HTTP API

Programs talk to the application over **`/api/v1`**: JSON over HTTP with a bearer key. The UI does not use it (it
calls the services directly); the API runs the same [commands](commands.md) as the UI and the models, plus a few
administration calls.

## Wiring

`ApiServlet` is mapped to `/api/*` (before Vaadin's `/*`, see [Getting started](getting-started.md#5-the-web-application)).
It only adapts the request to an `ApiRequest` (the body up to 16 MB, 256 MB for an extension JAR) and hands it to the
`ApiDispatcher` bean, which returns an `ApiResponse`, so the API is tested without HTTP.

What the commands work on comes from the application through an **`ApiTargets`** bean: the list of its objects, the
scope of a command called for one of them (`POST /api/v1/books/<uuid>/commands/<name>`) or for none, and the session point of a
call. Without one there are no targets and commands run in an empty scope.

## Keys

A key belongs to a user and acts as that user (`ApiKey`, an `ExtendableEntity`). Users manage their keys in the
settings (`ApiKeysView`); a user may have keys when they are an administrator or have the `API` permission.

The key is `<start>_<prefix>_<secret>`, where `<start>` is the application's `application-api-key-prefix` (its id when
not set; `ApiKeyService.tokenStart()`), `<prefix>` 12 characters that find the key, and the secret 32 random bytes.
`ApiKeyService.create` gives it once; the database keeps only the prefix and a SHA-256 of the whole key.
`authenticate(token)` gives the key's principal, or `null` for an unknown, deleted or expired key, a deleted user, or
one who lost the permission.

| Scope | Allows |
|---|---|
| `READ` | the targets, the runs, the commands whose every form is `readOnly` |
| `WRITE` | every command (includes `READ`) |
| `UPDATE` | `/admin/update` (administration) |
| `EXTENSIONS` | `/admin/extensions` (administration) |

Administration scopes are given only by an administrator and work only while the owner is one; the services check
`AdminGuard` again on every call.

## The request context

A call has no browser and gets no container session. `ApiDispatcher` makes an `ApiRequestAttributes` (a
`DetachedRequestAttributes`) with a copy of the user and the session point `ApiTargets` gives, and runs the call inside
it. `ThreadCopyRequestAttributes.create()` hands a detached context on as it is, so an `async` command sees the same
user on its worker. The language of a call is the user's.

## Calls

Every call needs `Authorization: Bearer <key>`; without a valid key the answer is `401`. Errors are
`{"error": "..."}` with `400`, `403` (a scope the key lacks), `404`, `409`, `413`, `422` (a command that reported an
error), `429` (too many runs), `500`, `503`.

| Call | Scope | |
|---|---|---|
| `GET /api/v1/version` | any | The application's name and version (`BuildInfo`), the commit, the API version. |
| `GET /api/v1/me` | any | The user and the key. |
| `GET /api/v1/openapi.json` | any | The OpenAPI 3.1 description (`ApiDocs`, which also serves a page that shows it). |
| `GET /api/v1/commands` | READ | The commands the key may run, with their forms. |
| `POST /api/v1/commands/<name>` | READ / WRITE | Runs a command without a target. |
| `GET /api/v1/books` | READ | The targets of the application (`ApiTargets`; the path is named after Marginalia's, which were the first). |
| `GET /api/v1/folders` | READ | The folders of the targets (`ApiTargets`). |
| `POST /api/v1/books/<uuid>/commands/<name>` | READ / WRITE | Runs a command on a target (`ApiTargets.scope`). |
| `GET /api/v1/runs/<id>`, `DELETE ...` | READ | A command that did not end within `wait` seconds goes on as a run: its state, its result; stop it. |
| `GET`, `POST /api/v1/admin/update`, `GET .../log` | UPDATE | The update of the installation. |
| `GET /api/v1/admin/extensions`, `PUT`, `GET`, `DELETE .../<jar>`, `POST .../<jar>/stop`, `.../start`, `GET .../log` | EXTENSIONS | The extensions: list, install or replace, stop, start, remove, logs. |

The body of a command call is `{"arguments": {"sides": 20}}` (named) or `{"arguments": [20]}` (positional), with
`"wait": <seconds>` (how long the call waits before it answers with a run) and `"confirm": true` (the answer to a
question the command asks).
