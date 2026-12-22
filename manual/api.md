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
  - src/main/java/com/github/enerccio/llm/commons/domain/security/model/ApiScopes.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/model/PlatformScope.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/model/ApiKeyKind.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/model/ApiAccess.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/service/ApiAccessService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/service/impl/ApiAccessServiceImpl.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/service/DeviceAuthorizationService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/service/impl/DeviceAuthorizationServiceImpl.java
  - src/main/java/com/github/enerccio/llm/commons/ui/main/OAuthServlet.java
  - src/main/java/com/github/enerccio/llm/commons/ui/components/ApiKeysView.java
  - src/main/java/com/github/enerccio/llm/commons/ui/components/ApiAccessView.java
  - src/main/java/com/github/enerccio/llm/commons/ui/dialogs/DeviceApprovalDialog.java
  - src/main/java/com/github/enerccio/llm/commons/ui/dialogs/PairDeviceDialog.java
  - src/main/java/com/github/enerccio/llm/commons/ui/dialogs/AuthorizationDialog.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/service/AuthorizationCodeService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/security/service/impl/AuthorizationCodeServiceImpl.java
  - protocol/src/main/java/com/github/enerccio/llm/commons/protocol/auth
verified: 702a116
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

A credential belongs to a user and acts as that user (`ApiKey`, an `ExtendableEntity`). Its kind (`ApiKeyKind`, an
extended attribute, so every kind lives in the same `api_keys` table and no migration is needed) is one of:

| Kind | Text | What it is |
|---|---|---|
| `KEY` | `<p>_<prefix>_<secret>` | A key the user made in the settings, with the scopes they chose. |
| `OAUTH` | `<p>a_<prefix>_<secret>` | The access token of a device approved with the device login (short-lived). |
| `REFRESH` | `<p>r_<prefix>_<secret>` | Its refresh token: a second row, the `partner` of the first; it authenticates no call. It is used once and keeps its `<prefix>` when it gets a new secret. |
| `LOCAL` | `<p>l_<prefix>_<secret>` | The access token of a client on the server's own machine, fetched over the local socket. |

`<p>` is the application's `application-api-key-prefix` (its id when not set; `ApiKeyService.tokenStart(kind)`),
`<prefix>` 12 characters that find the row, and the secret 32 random bytes. The text is given once; the database keeps
only the prefix and a SHA-256 of the whole text, and a text authenticates only as the kind its start names.
`authenticate(token)` gives the principal (`key`, `user`, `scopes`, `method`), or `null` for an unknown, deleted or
expired credential, a refresh token, a kind the administrator turned off, a deleted user, or one who may no longer use
the API. `authenticateHeader(authorization)` does the same for the whole `Authorization` header and, when the
configuration lets calls without credentials in ([no auth](#clients)), gives a call without the header the local user
with `AuthMethod.NONE`. The servlet calls `authenticateHeader(authorization, origin)` with the call's `ApiCallOrigin`
(its `Origin`, `Host` and `Sec-Fetch-Site` headers, and whether it came on the local socket): no auth lets a call
without credentials in only when it is the server's own (`ApiCallOrigin.isOwn`). The `Host` is `localhost`, a name
under `.localhost`, an IP address or the host of `publicUrl`; an `Origin`, when the call has one, has the host and port
of the `Host` or is the origin of `publicUrl`; `Sec-Fetch-Site`, when the call has it, is `same-origin` or `none`. A
call on the local socket is always the server's own. So a page of another site in a browser on the same machine, and a
name somebody else points at the machine, get `401`; a call with a credential is not judged by where it came from. A
server with no auth that is reached under a name sets `publicUrl`.

Users manage their credentials in the settings (`ApiKeysView`: the keys and the connected clients, which they can
revoke; a device with both its rows). A user has at most 25 keys and 25 clients; a device whose refresh token expired
is deleted when the user's next client gets its tokens. A user may have them when they are an administrator, have the `API` permission,
or the administrator opened the API to everyone (`ApiAccess.everyone`).

### Scopes

A key has a set of `ApiScope`s. `ApiScope` is an interface: the platform's scopes are the enum `PlatformScope` (the
constants `ApiScope.READ`, ... name them), and an application or an extension adds its own by implementing the
interface (usually an enum, with a stored `name()`, `isAdministration()`, a `label()` for the key dialog and the scopes
it `implies()`) and calling `ApiScopes.register(...)` when it starts (`unregister` when an extension unloads). The names
of all registered scopes must differ; a stored name no registered scope has grants nothing. `ApiScope.values()` lists
them in registration order, `ApiScope.normalized` adds what they imply.

| Scope | Allows |
|---|---|
| `READ` | the targets, the runs, the commands whose every form is `readOnly` |
| `WRITE` | every command (includes `READ`) |
| `UPDATE` | `/admin/update` (administration) |
| `EXTENSIONS` | `/admin/extensions` (administration) |

Administration scopes are given only by an administrator and work only while the owner is one; the services check
`AdminGuard` again on every call. A client (`OAUTH`, `LOCAL`) and a call without credentials get
`ApiScopes.deviceScopes()` instead (`READ` and `WRITE` unless the application sets others with `setDeviceScopes`), never
an administration scope.

## Clients

Besides the keys a user copies by hand, a client program can log in by itself. The wire format is the module
`protocol/` (`io.github.enerccio:llm-vaadin-commons-protocol`, packages `...protocol.auth`: plain Java and Gson, JSON
Schemas in `llm-commons-protocol/schemas` that the records follow), so a client in Java depends on it without Vaadin
or Spring; an application's own protocol module can refer to its schemas.

| Call | |
|---|---|
| `GET /.well-known/oauth-authorization-server` | The OAuth metadata (RFC 8414), `404` while the device login is off. |
| `POST /oauth/device_authorization` | A form with `client_id`, `client_name` and `pairing_offer`: the codes (RFC 8628). |
| `POST /oauth/token` | `grant_type=urn:ietf:params:oauth:grant-type:device_code` with `device_code` (polled; `authorization_pending`, `slow_down`, `access_denied`, `expired_token`), or `grant_type=refresh_token` with `refresh_token`: a new pair, the old one stops. A refresh token works once: when the one before the current one is sent again, the device is deleted (`invalid_grant`) and logs in again. |
| `POST /oauth/token` (password) | `grant_type=password` with `username`, `password`, `client_id` and `client_name`: the application's own apps, whose users may have no browser at hand to approve a device. The same pair a device gets; `invalid_grant` for a wrong login or password (throttled per address and locked out as the login page is), `403 access_denied` for a user who may not use the API. Offered while the device login is, and only when the endpoint has the `UserService` (`OAuthServlet` gives it). |
| `POST /oauth/local` | Only over the local socket: the token of a client on the server's machine, no key, no login; any other call gets `404`. |
| `GET /.well-known/oauth-protected-resource` | The API as a protected resource (RFC 9728, also under `/.well-known/oauth-protected-resource/<path>`): `resource` is `<server>/api/v1`, `authorization_servers` the server itself. `404` while the device login is off. A call of the API without a valid token gets `401` with `WWW-Authenticate: Bearer resource_metadata="<that URL>"`, which is how an MCP client finds where to log in. |
| `POST /oauth/register` | With an `AuthorizationCodeService`: a JSON body (RFC 7591) with `client_name` and `redirect_uris`; `201` with the `ClientRegistration` of a public client (`token_endpoint_auth_method` `none`). |
| `GET /oauth/authorize` | With an `AuthorizationCodeService`: the authorization request (`response_type=code`, `client_id`, `redirect_uri`, `state`, PKCE `code_challenge` with `code_challenge_method=S256`, nothing else). `302` to `/?authorize=<request>`, where the user logs in and allows the client in `AuthorizationDialog`; then back to `redirect_uri` with `code`, `state` and `iss`, or `error=access_denied`. An unknown client, a redirect URI it did not register, another `response_type` or a missing PKCE challenge gets an error page (`400`): the browser goes to the client only with the user's answer. |
| `POST /oauth/token` (code) | `grant_type=authorization_code` with `code`, `client_id`, `redirect_uri` and `code_verifier`: the same pair a device gets, the client named in the user's list. A code lives two minutes and works once. |

`OAuthServlet` (mapped to `OAuthServlet.PATHS`) hands the calls to `OAuthEndpoint`, which also gives `authInfo(base)`
(what is offered and where) for an application that describes its API. `DeviceAuthorizationService` keeps the waiting
devices in memory (ten minutes, at most 200: a new one takes the place of the one that waited longest, an approved one
last); the user approves one in `DeviceApprovalDialog` (the application's main view opens it
for `/?device=<code>` with `DeviceApprovalDialog.openIfAsked(location, ...)`) or by showing a QR code in
`PairDeviceDialog`: the `PairingLink` `<application id>://pair?server=...&offer=...`, which the client sends back as
`pairing_offer` so the screen that showed it finds the device: it names the device in place of the code and the user
approves or denies it there, with no code to type.

The **authorization code grant** is for clients that open a browser, MCP clients above all (Claude's connectors, desktop
agents). It is offered when the application declares a bean of `AuthorizationCodeService`
(`AuthorizationCodeServiceImpl`; `OAuthServlet` finds it, and without it the metadata has none of its endpoints) and calls
`AuthorizationDialog.openIfAsked(location)` after the login next to `DeviceApprovalDialog.openIfAsked`. Anyone may
register a client, so a registration proves nothing: the client's id carries its name and redirect URIs (no table,
nothing lost in a restart), and the dialog shows the client's name and where it returns to (the host of the redirect
URI). Redirect URIs are `https`, `http` only on the loopback address (any port, RFC 8252), or an app's own scheme that
is not one a browser runs (`javascript:`, `data:`, `file:` ... are refused), and none has a user before its host
(`https://a@b/`). Requests wait ten minutes in memory (at most 200: a new one takes the place of the one that waited
longest).

What is offered is the administrator's `ApiAccess` (`ApiAccessService`, Administration → API access, `ApiAccessView`):
keys, the device login, the API for everyone, the lifetimes of the access and refresh tokens. Turning a way off stops
its credentials at once; turning it on brings them back. The defaults are keys on, the device login off; an application
changes them with the `defaultOauth` / `defaultTokens` / `defaultEveryone` properties of the `apiAccessService` bean. The
server's own settings are the `apiConfiguration` bean (`ApiConfiguration`): `noAuth` and `noAuthUser` (a call without
credentials [of the server's own](#keys) acts as that user, else the first administrator; development only), `publicUrl` (the address in the links,
else the call's `Host`) and `localSocket` (the Unix domain socket a desktop launcher opens; a call on it has no port and
the socket's path as its local address, `isLocalSocket`). A local client works whatever the administrator offers.

## MCP

`POST /api/v1/mcp` is a server of the Model Context Protocol (`McpServer`): JSON-RPC 2.0 over the Streamable HTTP
transport, without sessions and without a stream of the server's own (`GET` and `DELETE` answer `405`). It speaks the
versions `McpServer.PROTOCOL_VERSIONS` (2025-11-25, 2025-06-18, 2025-03-26) and the methods `initialize`, `ping`,
`tools/list` and `tools/call`; a notification gets `202`. The key is the API's (`Authorization: Bearer`, any key with
`READ`): an agent's client either logs in by itself with the authorization code grant above or is given a key.

The tools are `McpTool`s: the application lists its own with an **`McpToolProvider`** bean (`tools()`, called for each
call in the user's request context, and optional `instructions()` for `initialize`), or declares `McpTool` beans; an
extension registers them with `ApiDispatcher.registerMcpTool` / `unregisterMcpTool`. A tool is listed to and called by a
key that has its `scope()`; `readOnly()` becomes the hint `readOnlyHint`. A tool's `IllegalArgumentException`,
`IllegalStateException`, `SecurityException` or `ApiException` is an error result with its message (the model may
correct the call), anything else `Internal error`. Two kinds are ready made:

- `McpTool.route(route, name, description, schema)` calls an `ApiRoute` of the application: the arguments named as the
  `{name}` segments of its path fill them (one segment each: an empty value, one with a `/`, `.` and `..` are an error
  result), the others go to the query of a `GET` / `DELETE` or to the JSON body of a
  `POST` / `PUT`; the answer's body is the result, `400` and above an error with the `error` text. The tool and the
  route can't drift apart.
- `McpTool.functions(definitions, bind, scope, readOnly)` offers `@LLMFunction` methods written for the application's
  own model (`FunctionRegistry.definitionsOf(type)`): their schemas as they are, called synchronously on the set `bind`
  makes for each call.

```java
public class MyMcpTools implements McpToolProvider {
    @Override public List<McpTool> tools() {
        List<McpTool> tools = new ArrayList<>(McpTool.functions(registry.definitionsOf(NoteTools.class),
                () -> registry.bind(NoteTools.class, new NoteToolsImpl()), ApiScope.READ, true));
        tools.add(McpTool.route(tagRoute, "tag_note", "Tags a note", schema));
        return tools;
    }
}
```

## The request context

A call has no browser and gets no container session. `ApiDispatcher` makes an `ApiRequestAttributes` (a
`DetachedRequestAttributes`) with a copy of the user and the session point `ApiTargets` gives, and runs the call inside
it. `ThreadCopyRequestAttributes.create()` hands a detached context on as it is, so an `async` command sees the same
user on its worker. The language of a call is the user's. For the time of the call the credential is also the
`WebhookActor`: an event the call causes carries it, so a receiver of the [webhooks](webhooks.md) can skip its own changes.

## Calls

Every call needs `Authorization: Bearer <credential>` (a key, or the access token of a client); without a valid one
the answer is `401`, unless no auth is on and the call sends no `Authorization` at all and is the server's own. Errors are
`{"error": "..."}` with `400`, `403` (a scope the key lacks), `404`, `409`, `413`, `422` (a command that reported an
error), `429` (too many runs), `500`, `503`.

| Call | Scope | |
|---|---|---|
| `GET /api/v1/version` | any | The application's name and version (`BuildInfo`), the commit, the API version. |
| `GET /api/v1/me` | any | The user, how the call was authenticated (`method`) and the key (`uuid`, `name`, `kind`, `scopes`, `expires`). |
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
