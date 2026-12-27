---
label: Entities and services
icon: database
order: 850
covers:
  - src/main/java/com/github/enerccio/llm/commons/domain/model
  - src/main/java/com/github/enerccio/llm/commons/domain/repository
  - src/main/java/com/github/enerccio/llm/commons/domain/service/BaseService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/OwnedService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/ExtendableService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/CleanupService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/TrashService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/SettingService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/ResourceService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/StorageLocationService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/TagRelationService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/ExtendedAttribute.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/CleanupReference.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/Fulltextable.java
  - src/main/java/com/github/enerccio/llm/commons/domain/listener
verified: d5d5269
---

# Entities and services

Every entity of an application on the library extends one of three base classes, and every service one of three base
services that match them. The levels add identity, ownership and extensible data.

```mermaid
classDiagram
    class BaseEntity {
        Long id
        String uuid
        boolean deleted
        Date creation
        Date modification
    }
    class OwnedEntity {
        User owner
    }
    class ExtendableEntity {
        byte[] extendedContent
        String _fulltext
        JsonObject attributes
    }
    BaseEntity <|-- User
    BaseEntity <|-- OwnedEntity
    OwnedEntity <|-- ExtendableEntity
    OwnedEntity <|-- Usage
    ExtendableEntity <|-- AI
    ExtendableEntity <|-- Protocol
    ExtendableEntity <|-- Setting
    ExtendableEntity <|-- Resource
    ExtendableEntity <|-- Tag
    ExtendableEntity <|-- TagRelation
```

## Base classes

| Class | Adds | |
|---|---|---|
| `BaseEntity` | `id`, `uuid`, `deleted`, `creation`, `modification` | `id` is the database key, used inside one installation only; `uuid` is the stable identity used wherever an entity leaves the database (URLs, backups, exports, plugin data). `equals`/`hashCode` use the `id`. |
| `OwnedEntity` | `owner` (column `userId`) | The user the row belongs to; `null` for installation-wide rows. When a user is purged, everything they own goes with them. |
| `ExtendableEntity` | `extendedContent`, `_fulltext`, `attributes` | The extended attributes (below) and the data of plugins. |

### Soft delete

`delete(entity, false)` only sets `deleted = true`: every finder skips the row, but it stays, other rows may still
point at it, and the user can restore it from the trash (`TrashService`; its `find` pages across all the types, newest
first, reading at most `offset + limit` rows of each). The administrators' cleanup
(`CleanupService`) purges deleted rows nothing needs any more. `delete(entity, true)` removes the row at once.

What only the application knows of the trash is its `TrashPolicy` bean: the kinds that can be deleted for good, what
goes with them, the work around a restore or a delete for good, and the texts of the button and the question of that
delete (`permanentDeleteHint()`, `permanentDeleteConfirmation()`; the defaults speak of objects only).

A service whose entity owns other rows overrides `delete` and soft deletes the owned rows first, so the trash and the
cleanup see the group as one.

**Restore points.** A soft delete marks the row with the restore point of its transaction (`ExtendableEntity.deletedIn`,
an extended attribute; `RestorePoints.mark`, done by `JpaBaseRepository.delete`): a delete and the deletes of what it
owns share it. A restore leaves the owned rows that another restore point marks in the trash, so a row the user
deleted on its own before stays there when the row that owns it comes back (it can then be restored by itself). A row that is
already deleted keeps its mark. A row without one comes back with its owner, as before: deleted before there were
restore points, or by a bulk update of an application's repository (an `UPDATE ... SET deleted`), which marks nothing. Code that deletes a
single row by setting `deleted` itself calls `RestorePoints.mark` too, so a row deleted on its own is always marked.

`TrashPolicy.beforePermanentDelete` runs before the checks of a delete for good (what it moves no longer blocks it) and
touches only the database: a refused delete is rolled back. Work outside the database (files) goes into
`afterPermanentDelete`, called after the commit.

The cleanup (`purge`) analyses in a read-only transaction (a write transaction of SQLite begins with the write lock)
and purges in a short write one; when the trash changed in between it analyses again under the lock. The soft
references in extended attributes, which SQL can't search, are read once per transaction.

### Cleanup references

`CleanupService` builds a reference model from the Hibernate metamodel and `@CleanupReference`:

| Policy | Means |
|---|---|
| `STRONG` (default of JPA associations) | The referenced row can't be purged while the reference exists. |
| `OWNED_BY` | The referencing row belongs to the referenced one and is purged with it. |
| `OWNS` | The referenced row belongs to the referencing one and is purged with it, unless referenced elsewhere. |
| `WEAK` | No obstacle to the purge; the reference is cleared. |

A field that holds the id of another entity without being an association (a *soft reference*, a column or an
extended attribute) is annotated with `target` (the entity class) or `targetClassField` (the field holding the class
name, for polymorphic references like tag relations and resources). Plugins add references through
`CleanupService.CleanupContributor`.

## Extended attributes

Most of an entity's data is not in columns but in one JSON document in the `extendedContent` blob (gzipped from 256
bytes on). Two kinds of fields go there:

- fields annotated **`@ExtendedAttribute`** (also `@Transient`): `String`, numbers, `Boolean`, `Date` (ISO-8601 in UTC),
  enums, and with `inject = true` any type (a `JsonObject` stored flat as `<injectPrefix>_<key>`, other types through
  Gson);
- **`attributes`**, a free `JsonObject` for plugins, stored as `attributes_<key>`. A plugin keeps its data under its own
  key: `entity.getAttributes().add("myplugin", data)`.

`ExtendableEntityListener` parses the document after load; `JpaExtendableRepository.save` serializes it before the
write. Prefer an extended attribute over a new column: it needs **no migration** and travels with backups and
exports. Use a column only for what the database must query, sort, index or join on.

!!!warning Extended attributes are saved only through `save`
They are invisible to Hibernate's dirty checking. Changing one on a managed entity and letting the transaction commit
stores nothing: call the service's `save`.
!!!

Fields marked **`@Fulltextable`** (a column or an extended attribute) are copied, one per line, into the `_fulltext`
column on every save, for searches.

## Services

| Base | For | Adds |
|---|---|---|
| `BaseService` / `BaseServiceImpl` | `BaseEntity` | `find(id)`, `find(entity)` (reload), `find(uuid)` → id, `findAll()`, `findAllIds()`, `save`, `saveWithoutEvent`, `saveWithoutModification`, `delete(entity, hard)`, `evict` |
| `OwnedService` / `OwnedServiceImpl` | `OwnedEntity` | `findAllForUser()`, `findAllIdsForUser()`, `findForUser(uuid)`, `findAll(user)`; `save` makes the current user the owner of a new entity |
| `ExtendableService` / `ExtendableServiceImpl` | `ExtendableEntity` | the serialization of the extended attributes on `save` |

Repositories have the same three levels (`JpaBaseRepository` → `JpaOwnedRepository` → `JpaExtendableRepository`); a
repository names its entity class and gets the generic queries.

- **Writes check the owner.** `save`, `saveWithoutEvent`, `saveWithoutModification` and `delete` of an `OwnedService`
  look up the owner the row has in the database (not the one the object says): a user writes only their own rows and
  rows without an owner (installation-wide), and can't give a row, or a new entity, to another user; an administrator
  writes any. Work without a session (a scheduled job, the start of the application) is not checked, nor work the
  application does for every user inside `ApplicationWork.call(...)` (the data migrations run in it; never wrap
  something a user asked for). A refusal is a `SecurityException`. A service may be stricter (an AI is written only by
  its owner, administrators too); a service's own bookkeeping on a row of whoever it belongs to uses
  `saveWithoutModificationOrOwnerCheck` (the last use of an API key).
- **`find(id)` checks neither the owner nor `deleted`.** Use it only for ids taken from the user's own data. Anything
  from outside (a URL, an upload, a backup) goes through `findForUser(uuid)`, which returns `null` for other users' and
  deleted rows.
- **`find(entity)` reloads**: entities the UI holds are detached and may be stale.
- **`save` returns the managed copy** (a `merge`): keep using what it returns. Its extended attributes are those of
  the saved object, also the ones set to null (`ExtendableEntityListener.keepCleared`).
- `saveWithoutEvent` stores `extendedContent` as it is (copied from a backup), without serializing the fields first.

## The entities of the library

| Entity | |
|---|---|
| `User`, `Permission`, `ApiKey` | Users, what an administrator allowed them, the keys of the HTTP API. See [Security](security.md). |
| `AI` (`OpenAICompatible`, `ExtensionAI`), `Protocol` (`ChatCompletionProtocol`), `Usage` | Model servers, the request settings, the tokens used. See [Models](models.md). |
| `Setting` (`AppSettings`, `NotificationSettings`, the application's `BaseUserSetting`) | Settings of the installation and of each user: `SettingService.getOrCreate(Type.class)` (current user), `getOrCreateApp(Type.class)` (installation). |
| `Resource` | A stored file (an image, an attachment) in the user's folder, optionally linked to an object (`clazz` + `objectId`). `ResourceService`; unused files are collected by `ResourceGarbageService`. The file of an external one is in a [storage location](#storage-locations). |
| `Tag`, `TagRelation` | Tags of the user and their links to objects (`clazz` + `objectId`, positive or negative). |
| `Job`, `JobCall` | The job log. |
| `Gpu`, `GpuLock`, `GpuStep` | Shared GPUs, administrators only. See [GPU locks](gpu-locks.md). |

`clazz` columns hold `Class.getName()` of the target: renaming or moving an entity class that tags or resources point
at needs a data migration.

## Storage locations

The files of resources are in the data folder of the application. An application can let its administrator open other folders, for
example on a mounted disk, to chosen users for big files: declare `StorageLocationServiceImpl` as a bean and show
`StorageLocationsPanel` on the Admin page. The locations are kept in `AppSettings.storageLocations`, so nothing has to be migrated.
Without the bean every external file is unavailable.

| Mode | Files |
|---|---|
| `MANAGED` | `StorageLocationService.store` copies a stream into `<folder>/<uuid of the user>/<uuid>.<extension>`. `ResourceGarbageService` lists and deletes the ones no resource uses, once they are an hour old. |
| `LINKED` | `listFiles` and `attach` reference files that are there. Nothing is ever written, moved or deleted. |

`Resource.isExternal()` marks a resource whose file is in a location; `getPath()` is `<id of the location>/<path in it>`. Never use the
path: `ResourceService.getResourceFile` resolves it (`StorageLocationService.resolve`) for the owner of the resource, at every call:

- The owner must be allowed to use the location, and a managed file must be in the owner's own folder. So a path from an imported
  export can't name the file of somebody else (`addReference` makes a resource of one).
- The real path must be inside the real folder of the location. `..`, absolute paths, hidden files and links that lead out are refused.
- The folder must not overlap the folder of the application (its database and its key).
- A managed folder holds the marker file `.storage-location` with the id of the location. Without it the disk counts as not mounted:
  nothing is written, and the clean-up skips the location.

When any of this fails the file is *unavailable*: `getResourceFile` gives a file that does not exist, `getResourceData` throws an
`IOException`. `copy` shares the file, `replace` stores the new content in the data folder, and `hash` is null, so external files take no
part in the deduplication.

`ResourceStreamHandler` (`ui.widgets`) is the `DownloadHandler` for big files, external or not: it reads from the disk, answers range
requests (`ByteRange`), and checks the right at every request with `ResourceService.findForReader`.

## Adding an entity to an application

1. The class extends `ExtendableEntity` (usually), with its columns and `@ExtendedAttribute` fields.
2. A Flyway migration creates the table, and the class goes into `persistence.xml`.
3. A repository (`JpaExtendableRepository`) and a service (`ExtendableServiceImpl`) with their beans in the Spring XML.
4. `@CleanupReference` on soft references; a cascade in `delete` for owned rows.
