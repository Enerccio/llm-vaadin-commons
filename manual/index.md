---
label: Overview
icon: home
order: 1000
covers:
  - pom.xml
  - src/main/java/com/github/enerccio/llm/commons
verified: 8e4b4ba
---

# LLM Vaadin Commons

LLM Vaadin Commons is a Java library for building **self-hosted web applications that work with language models**.
It gives an application everything that has nothing to do with its own subject: users and logins, models and
inference, prompt templates, settings, stored files, tags, a trash, backups, plugins, commands, an HTTP API and a set
of Vaadin widgets. The application adds its own entities, pages and prompts on top.

It is the platform layer of [Marginalia](https://github.com/Enerccio/Marginalia), split out so that other
applications can be built on it.

| | |
|---|---|
| Language | Java 25 |
| UI | [Vaadin Flow](https://vaadin.com/flow) 25, server-side components |
| Wiring | Spring Framework (XML configuration, no Spring Boot) |
| Data | Hibernate on SQLite, schema by Flyway |
| Plugins | OSGi bundles (Apache Felix), loaded at runtime |
| Artifact | `io.github.enerccio:llm-vaadin-commons` (+ `tests` test-jar) |
| Packages | `com.github.enerccio.llm.commons.*` |
| API reference | [Javadoc](https://enerccio.github.io/llm-vaadin-commons/javadoc/) |

## What is in it

| Area | Packages | Pages |
|---|---|---|
| Entities, services, repositories, soft delete, extended attributes, cleanup and trash | `domain.model`, `domain.service`, `domain.repository`, `domain.traits` | [Entities and services](entities-and-services.md) |
| Users, login, permissions, API keys, administrators | `domain.security`, `ui.main` | [Security](security.md) |
| Models: AIs, protocols, inference, the gate, limits, usage, tokenizers, tools, GPU locks | `domain.service.inference`, `domain.service.tool`, `domain.service.gpu` | [Models and inference](models.md), [GPU locks](gpu-locks.md) |
| Handlebars prompt templates with SillyTavern macros | `domain.templates` | [Templates](templates.md) |
| Plugins: OSGi, `@Extendable` hooks, extension AIs, CSS, localization, places in the UI for plugins | `extensions`, `instruct`, `domain.service` | [Extensions](extensions/index.md) |
| Commands (a command bar, the API, tools of agents) | `domain.service.command` | [Commands](commands.md) |
| HTTP API | `api` | [HTTP API](api.md) |
| Widgets, dialogs, menus, shortcuts, notifications, JavaScript, styles | `ui.*` | [User interface](ui.md), [Custom components](custom-components.md) |
| Texts in seven languages (Chinese from an extension) | `loc` | [Localization](localization.md) |
| Folder, settings, the database, backups, version | `Configuration`, `DatabaseCheck`, `utils.BuildInfo` | [Configuration](configuration.md) |
| Test base, mock model server, CRUD contracts | test-jar | [Testing](testing.md) |

## Where to start

1. [Getting started](getting-started.md): add the library to an application and wire it.
2. [Architecture](architecture.md): the few rules everything else follows (weaving, transactions, the current user,
   threads).
3. The page of the area you need, and the [Javadoc](https://enerccio.github.io/llm-vaadin-commons/javadoc/) for the
   details of a class.

[Building and contributing](building.md) describes how to build the library, its documentation, and the checks that
keep both honest.
