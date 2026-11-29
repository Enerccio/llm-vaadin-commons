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
verified: 8e4b4ba
---

# HTTP API

Programs talk to the application over **`/api/v1`**: JSON over HTTP with a bearer key. The UI does not use it (it
calls the services directly); the API runs the same [commands](commands.md) as the UI and the models, plus a few
administration calls.

## Wiring

`ApiServlet` is mapped to `/api/*` (before Vaadin's `/*`, see [Getting started](getting-started.md#5-the-web-application)).
It only adapts the request to an `ApiRequest` (the body up to 16 MB, 256 MB for an extension JAR sent with a key
that has the scope `EXTENSIONS`; the key is checked first, `ApiDispatcher.authenticate`, and the body of a call without a
valid key is not read) and hands it to the
`ApiDispatcher` bean, which returns an `ApiResponse`, so the API is tested without HTTP.

What the commands work on comes from the application through an **`ApiTargets`** bean: the name of its objects in the
paths (`collection()`, for example `items`, and `item()`, `item`), their list (`GET /api/v1/items`), the scope of a
command called for one of them (`POST /api/v1/items/<uuid>/commands/<name>`) or for none, the session point of a call
and the texts of these calls in the description. Without one (or with `collection()` null, the default) the API has no
target calls and commands run in an empty scope.

```java
public class ItemApiTargets implements ApiTargets {
    @Override public String collection() { return "items"; }
    @Override public String item() { return "item"; }
    @Override public JsonArray list(ApiRequest request) { ... }          // request.flag("all"), request.query("x")
    @Override public BaseCommandScope scope(String uuid, SessionPoint point, boolean confirm) { ... }
}
```

## Calls of the application

Any other call is an **`ApiRoute`**: a bean of the application, or registered by an extension with
`ApiDispatcher.registerRoute(route)` (and `unregisterRoute` in `onExtensionUnload`). It gives its description
(`ApiDocs.Route`: method, path with `{name}` segments, the scope, null for any key, and the texts) and answers the
call:

```java
public class TagsApiRoute implements ApiRoute {
    @Override
    public ApiDocs.Route route() {
        return new ApiDocs.Route("GET", "/tags/{tag}", ApiScope.READ, "Tags", "One tag", null, false,
                ApiDocs.Body.NONE, ApiDocs.Answer.OBJECT);
    }

    @Override
    public Map<String, String> pathParameters() { return Map.of("tag", "The name of a tag"); }

    @Override
    public ApiResponse handle(ApiCall call) throws Exception {
        return ApiResponse.json(200, tagService.describe(call.parameter("tag")));
    }
}
```

The dispatcher authenticates the key, runs the route in the request context of its user, checks the scope and maps the
exceptions as for its own calls; the description lists the route. A route can't take the path of another call (the
names of the parameters don't matter) nor one under `/admin`: `registerRoute` throws.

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
| `GET /api/v1/<collection>` | READ | The targets of the application (`ApiTargets.list`), when it has some. |
| `POST /api/v1/<collection>/<uuid>/commands/<name>` | READ / WRITE | Runs a command on a target (`ApiTargets.scope`). |
| the application's | its own | Its `ApiRoute`s. |
| `GET /api/v1/runs/<id>`, `DELETE ...` | READ | A command that did not end within `wait` seconds goes on as a run: its state, its result; stop it. |
| `GET`, `POST /api/v1/admin/update`, `GET .../log` | UPDATE | The update of the installation. |
| `GET /api/v1/admin/extensions`, `PUT`, `GET`, `DELETE .../<jar>`, `POST .../<jar>/stop`, `.../start`, `GET .../log` | EXTENSIONS | The extensions: list, install or replace, stop, start, remove, logs. |

The body of a command call is `{"arguments": {"sides": 20}}` (named) or `{"arguments": [20]}` (positional), with
`"wait": <seconds>` (how long the call waits before it answers with a run) and `"confirm": true` (the answer to a
question the command asks).
