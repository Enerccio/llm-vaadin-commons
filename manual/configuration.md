---
label: Configuration
icon: gear
order: 900
covers:
  - src/main/java/com/github/enerccio/llm/commons/Configuration.java
  - src/main/java/com/github/enerccio/llm/commons/DatabaseCheck.java
  - src/main/java/com/github/enerccio/llm/commons/utils/BuildInfo.java
verified: e292d81
---

# Configuration

The library reads two things from the application: **who it is** (`BuildInfo`) and **where and how it runs** (the
`Configuration` bean). Neither has defaults that name an application.

## Who the application is: `BuildInfo`

`BuildInfo.current()` reads `META-INF/build-info/build-info.properties` from the application's class path (filtered by
the Maven build) and the commit from `git.properties` (`git-commit-id-maven-plugin`):

| Key | Used for |
|---|---|
| `application-name` | The name shown in the UI (titles, the footer, the API's `/version`). |
| `application-id` | The prefix of everything stored: the folder `~/.<id>`, settings, cookies, browser storage keys, backups, the label of the secrets. Never change it once users have data. |
| `application-manual` | The link to the user manual (help menu). |
| `application-api-key-prefix` | The start of the [API keys](api.md#keys) (`<prefix>_...`); default the id. |
| `<id>-version`, `<id>-build-timestamp` | The version and build time: the footer, the API, the update check. |

```properties
application-name=Example
application-id=example
application-manual=https://example.org/manual
application-api-key-prefix=exk
example-version=${project.version}
example-build-timestamp=${example.build.timestamp}
```

Runtime-only names that are not stored (JavaScript globals, DOM events, CSS classes) use the fixed prefix `llmc`.

## Where it runs: `Configuration`

The `configuration` bean of the application's Spring XML:

```xml
<bean name="configuration" class="com.github.enerccio.llm.commons.Configuration">
    <property name="folder" value="${example.data:}" />
    <property name="databaseSchema" value="#{T(org.example.ExampleDatabase).SCHEMA}" />
    <property name="allowPersistentLogin" value="${example.allow-persistent-login:true}" />
    <property name="persistentLoginInfoTTL" value="${example.persistent-login-ttl:2592000}" />
    <property name="trustedProxies" value="${example.trusted-proxies:}" />
    <property name="cookieNamespace" value="${example.cookie-namespace:}" />
</bean>
```

| Property | |
|---|---|
| `folder` | The application folder. Empty: `~/<defaultFolderName>`. |
| `defaultFolderName` | Default `.<id>`. |
| `databaseSchema` | The migrations and core tables of the database (`DatabaseCheck.Schema`), see below. |
| `allowPersistentLogin`, `persistentLoginInfoTTL` | The "keep me logged in" cookie and its lifetime in seconds (default 30 days). |
| `trustedProxies` | Comma separated addresses or CIDR ranges whose `X-Forwarded-For` is believed; empty ignores the header. |
| `cookieNamespace` | A name in the cookie names, so two applications on one host don't read each other's cookies. |
| `secretLabel` | The label the HMAC keys are derived under; default the id. Set the old id when the id changes. |
| `saveAsyncStacks` | Keeps the stack of the caller of async work for error reports (development). |

How a value reaches the property is the application's choice. With Spring's placeholders, a `-D` system property or an
environment variable (`EXAMPLE_DATA` for `example.data`) overrides a properties file, which is what Marginalia does.

## The folder

```
~/.<id>/
  <id>.sqlite         the database (plus -wal, -shm)
  secret.key          the key of the secrets in the database (mode 600, made on the first start)
  data/               files of the users (images, resources), per user
  db-backups/         database backups, pre-migration and pre-restore copies
  extensions/         plugin JARs and their logs
```

**`secret.key`** encrypts the secrets stored in the database (model API keys, GPU step headers: `encrypt`/`decrypt`,
values start with `enc:`) and derives the HMAC keys (`hmac(purpose, data)`). It is kept outside the database, so a
database backup alone reveals no secret; a backup without the key loses them. A key readable by others is logged as a
warning.

## The database

The library has **no migrations of its own**: the application owns the schema, as Flyway migrations in its class
path, and declares them with a `DatabaseCheck.Schema(migrationLocation, coreTables)`. The core tables are what a
file must have to be accepted as the application's database: the start, a restore and the pre-migration backup check
against them (`DatabaseCheck.check`), so a wrong file is refused instead of being migrated. The library's tables
(`users`, `settings`, `ais`, `protocols`, `tags`, `t2e`, ...) must be created by the application's migrations; the
test schema `src/test/resources/platform-test-migration/V1__platform.sql` is the reference.

Before Flyway migrates an existing database, a copy goes to `db-backups/pre-migration-*` (the last three are kept). A
restore is staged next to the database (`.restore`), checked, swapped in before the data source exists and migrated;
when it fails the previous database is put back and the file kept as `rejected-restore-*`.
