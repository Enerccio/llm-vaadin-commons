---
label: Security
icon: shield-lock
order: 800
covers:
  - src/main/java/com/github/enerccio/llm/commons/domain/security
  - src/main/java/com/github/enerccio/llm/commons/ui/main/LoginCheckRoute.java
  - src/main/java/com/github/enerccio/llm/commons/bound/SessionCookie.java
  - src/main/java/com/github/enerccio/llm/commons/Configuration.java
verified: 702a116
---

# Security

## Users and login

`User` (`domain.security.model`) is a `BaseEntity`: a login, a full name, a password hash, the administrator flag.
`UserService` creates, changes, unlocks and deletes users; deleting a user and the purge of their data are
administrator operations. The service checks who writes a user itself, the screens only hide what is not allowed:
`create(user, password)` and a `save` of a new user are for whoever sets the installation up (no user exists yet) and
for administrators after that; `save` of an existing user is for an administrator or the user themselves, who can't
make themselves an administrator; `changePassword` is for an administrator or the user; `delete` for administrators
(`SecurityException` otherwise). What the service saves on its own (the counters of a login, a saved login through
`rememberLogin`) is not checked this way: nobody is logged in at that moment.

The login names the user's data folder (`Configuration.getUserDataFolder`, `data/<login>`), so `UserService.save` checks
a new or changed login against `LoginRules` (`domain.security`): a plain file name (none of `/ \ : * ? " < > |`, no
control character, no dot or space at its ends, not a Windows device name, not `...-deleted`, the name of the folder of a
deleted user), and not the login of another user in another case (`isLoginAvailable`; one folder on a file system that
ignores the case). A login that stays is not checked, so a user from before the rules still logs in. A rename moves the
data folder with the login, tells the caller's session the new login and ends the other sessions of the user; it is
refused when a folder of the new name exists.

Pages log in through `LoginCheckRoute` ([Getting started](getting-started.md#6-pages-that-log-in)):

- The password is checked by the application's `authenticate`, through `UserService`; repeated failures lock the
  user for a growing time (`failedLogins`, `lockedUntil` of the user), which an administrator can unlock. The
  password is hashed with no transaction open (a write transaction holds the only write lock of the database): the
  user is read first, and a write transaction is opened only to store a failure, the end of a lockout or a hash with
  more rounds, on the user as it is by then (a password changed in between makes the attempt neither a login nor a
  failure). An address that is blocked gets its answer without a hash.
- **Saved logins** ("keep me logged in") are cookies `_<id>_rememberMe_*` holding a login, an identifier and a secret
  (`PersistedLoginInfo`, stored hashed). `Configuration.allowPersistentLogin` turns them off (the
  login page does not offer them and `UserService` accepts none, also not one saved before),
  `persistentLoginInfoTTL` (seconds, 30 days by default) ends one that was not used for that long; `cookieNamespace`
  separates two installations on one host. Every use gives the cookie a new secret; the secret before stays valid for
  five minutes (`UserServiceImpl.PREVIOUS_SECRET_GRACE_MILLIS`) for requests sent with the old cookie, which get in
  without a renewal of their own. The secret before the current one that comes later than that means two hold the
  cookie: the saved login is deleted, and both log in again. The tabs of one browser come back together after a restart of the server, all with
  the same cookie: `LoginCheckRoute` checks the cookies of one login one after another, and does not delete the cookies
  of a saved login that still exists (the browser may already hold its renewed ones), only those of one that is gone.
- The **session cookie** is `JSESSIONID` unless the setting `<id>.session-cookie` names another
  (`SessionCookie.configure`), for two applications behind one host name.
- Behind a reverse proxy, `Configuration.trustedProxies` names the proxies whose `X-Forwarded-For` is believed
  (`ClientAddressResolver`).

## Administrators

`AdminGuard.requireAdmin()` is the server-side check of services that only administration screens use. It **loads the
user from the database** instead of trusting the session's copy, so a user demoted during a session loses the access at
once. It needs a request: code that runs without one (the backup schedule, extension loading at start) is not guarded.

## Permissions

What an administrator allowed a user is a `Permission` row of a `PermissionType` (stored by name: never rename a
constant), with optional settings of its own (limits). `PermissionService` is read by anyone and changed only by
administrators; administrators need no permissions, callers check `AdminGuard.isAdmin()` first.

| Type | Allows |
|---|---|
| `CREATE_AI` | Own AIs; without it the user uses the AIs administrators share. |
| `HELPER` | The help assistant. |
| `API` | Keys of the HTTP API. |
| `NOTIFICATIONS` | Messages from the server to an address the user typed (a webhook). |
| `WEB_SEARCH` | The application's language models may search the web and read pages and documents for the user. |
| `AGENTS`, `VERSION_HISTORY` | Used by the application that defines the features. |

The administrators' *Permissions* dialog (`ui.dialogs.permissions`) edits them.

## API keys

`ApiKeyService` manages the bearer credentials of the [HTTP API](api.md): the keys users make and the tokens of
clients (devices approved with the OAuth device login, clients on the server's own machine). A text is given out once;
only its prefix and a SHA-256 hash are stored. Each key has a set of `ApiScope`s (`READ`, `WRITE`, and the
administration scopes `UPDATE`, `EXTENSIONS`, ..., which only an administrator can give and which work only while the
owner is one; applications add their own); a client gets the device scopes, never administration. A credential of a
user who loses the `API` permission stops working (unless the administrator opened the API to everyone), as does one of
a kind the administrator turned off. A device is approved by the logged-in user in the UI, never by the device's own
request; a local token needs the server's Unix socket, which only the user who may read the data folder reaches.

## Secrets

- **Encrypted columns.** Secrets stored in the database (the API keys of model servers, the headers of GPU steps) are
  encrypted with `Configuration.encrypt` / `decrypt` (AES-GCM, prefix `enc:`). The key is `secret.key` in the data
  folder, created on the first start (256 random bits) with mode 600 and **never in the database**, so a database
  backup alone reveals no secret. Keep the file with the backups. `encrypt` leaves a value that is already encrypted (with
  this key or another installation's) as it is; a typed secret that only starts with `enc:` is encrypted like any other.
- **Derived identifiers.** `Configuration.hmac(purpose, data)` derives identifiers that leave the application (for
  example the session ids sent to model servers) under the label `<secretLabel>:<purpose>`. The label is the
  application id unless `secretLabel` is set: an application that changes its id sets the old one to keep its
  identifiers.

## Calling addresses users typed

`OutboundAddressGuard` is the one place that decides whether the server may call an address someone typed (a webhook, a
backend of a plugin). A client built with `OutboundAddressGuard.publicOnly(builder)` resolves the host once, refuses
private and local addresses (unless the permission allows them) and connects to the address it checked, which closes
DNS rebinding. It is plain JDK, usable by plugins. `isPrivate` refuses the loopback, private, link-local, shared
(100.64/10), benchmarking (198.18/15), reserved (240/4) and multicast ranges and the IPv4 addresses inside IPv6 ones
(mapped, compatible, 6to4 `2002::/16`, NAT64). The address of an AI is not checked: a model server on the local network
is the usual case, so the permission to create AIs is also the permission to reach the server's network.

## What else is guarded

- **Failed logins** are logged with the address, and with the login only when the user exists: a password typed into
  the name field does not land in the log.
- **The end of a session** (a logout, a password change, *log out everywhere*, a timeout) stops the generations its
  pages started (`Runs.stopGenerationsOf`, from `SessionManager.onSessionDestroy`): no one is there to see them. Agents
  and other runs of the user keep going.
- **The trash** skips the key of another user's object like a key that does not exist (restore, delete for good, the
  extended content), so a user can't learn which ids exist.
- **The job log** is written only by `JobService` itself, from its writer thread (the sink of `Jobs`); `persist` from
  another thread needs an administrator. `DatabaseBackupService.createScheduledBackup` is for administrators too (the
  scheduled job goes around it).
- **Templates** reach nested values ({%{`{{item.name}}`}%}) through `GuardedValueResolver`: the getters of beans and maps,
  methods without arguments only on the JDK's types ({%{`{{list.size}}`}%}), never a `User`, an `AI`, the `Configuration`,
  the security classes, the framework or reflection.
