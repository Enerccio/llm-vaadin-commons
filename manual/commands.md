---
label: Commands
icon: terminal
order: 500
covers:
  - src/main/java/com/github/enerccio/llm/commons/domain/service/CommandService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/command
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/CommandServiceImpl.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/CommandBundleService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/CommandBundleServiceImpl.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/Command.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/CommandParameter.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/CommandParameterSignature.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/CommandReturn.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/CommandTexts.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/CommandTextSource.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/CommandDataSeverity.java
verified: 5aefdbe
---

# Commands

A **command** is an action with a name, typed parameters and a result, which the application, its plugins, the HTTP
API and models (as functions of an agent) can run: one implementation for every caller. `CommandService` is the
registry and the dispatcher.

## A suite

A suite is a plain class whose public `void` methods take a `CommandContext` and are annotated `@Command`:

```java
public class DiceCommands {

    @Command(commandName = "roll", humanNameText = "Roll a die",
            descriptionText = "Rolls a die with the given number of sides.",
            llmDescriptionText = "Returns a random integer from 1 to the number of sides. No side effects.",
            dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE,
            signature = @CommandParameterSignature(
                    @CommandParameter(name = "sides", type = Integer.class, descriptionText = "Number of sides")),
            returns = @CommandReturn(name = "result", type = Integer.class, descriptionText = "The number rolled"))
    public void roll(CommandContext context) {
        int sides = context.get("sides", Integer.class);
        context.setReturn(ThreadLocalRandom.current().nextInt(sides) + 1);
    }
}
```

```java
List<CommandDefinition> definitions = commandService.registerCommands(new DiceCommands());   // onExtensionLoad
commandService.unregisterCommands(suite);                                                   // onExtensionUnload
```

- Methods with the same `commandName` are **overloads**: each declares its `signature`, and a call goes to the one
  that fits. No signature means any arguments (`context.getPositional()`).
- Text arguments are converted to the declared types; a value that can't be converted fails the call, not the method.
- A suite is **stateless**: commands are shared by all users and run in parallel. What a command needs it reads when it
  runs, from the services (which resolve the current user) and the session.
- Declare `dataSeverity` (`DESTRUCTIVE` by default; `NON_DESTRUCTIVE` for a command that changes nothing that exists),
  `readOnly`, `async` (the command finishes later, from another thread), `availableForAgent`, `availableInMacros` (a
  read-only command a template may call), `batch`.
- A parameter can say more for a model: `optional`, `defaultValue`, `allowed`, `min` / `max`.

## Texts

Each text is either a plain string in `@Command` (`humanNameText`, `descriptionText`, `llmDescriptionText`, a
parameter's `descriptionText`, the return's `descriptionText`) or a localization key in a **text annotation** next to
it. The library's text annotation is `@CommandTexts` with `L` keys (`@CommandParameterText` for parameters); an
application declares its own for its key enum and marks it `@CommandTextSource`, which is how the registry finds it:

An application's own text annotation, for its key enum `E`:

```java
@Documented
@CommandTextSource
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface ExampleCommandTexts {
    E[] humanName() default {};
    E[] description() default {};
    E[] llmDescription() default {};
    E[] returns() default {};
    ExampleParameterText[] parameters() default {};     // String name(); E[] description();
}
```

```java
@Command(commandName = "roll", dataSeverity = CommandDataSeverity.NON_DESTRUCTIVE,
        signature = @CommandParameterSignature(@CommandParameter(name = "sides", type = Integer.class)),
        returns = @CommandReturn(name = "result", type = Integer.class))
@ExampleCommandTexts(humanName = E.LABEL_ROLL, description = E.DESC_ROLL, llmDescription = E.DESC_ROLL_LLM,
        parameters = @ExampleParameterText(name = "sides", description = E.DESC_ROLL_SIDES),
        returns = E.DESC_ROLL_RESULT)
public void roll(CommandContext context) { ... }
```

The elements are arrays only so that "not given" can be told apart; write one value. `registerCommands` throws for both
forms of one text, a missing human name, or a parameter text whose name is not in the signature.

## Running

```java
CommandRun run = commandService.execute("roll", Map.of("sides", 20));
CommandRun run = commandService.executePositional("roll", List.of(20));
CommandRun run = commandService.executeLine("/roll 20");
```

The `CommandRun` gives the result, the failure and the status (`setStatus`, `setSubStatus` of the context while it
works). A command asks the caller with `context.confirm(question)` and checks `isTerminated()` in long loops.

**Scope.** What a command works on beyond the user is its scope: `BaseCommandScope` is what the framework needs
(whether an agent calls, how to ask the caller); an application extends it with its own objects and passes it to
`execute(..., scope)`; a command reads it with `context.getScope()`.

## Callers

- The application's command bar or command line (`CommandLine` parses a line, `CommandHelp` writes the help).
- The [HTTP API](api.md): `READ` keys run read-only commands, `WRITE` keys any.
- Models: the definitions become functions with a JSON schema, `llmDescription` is what the model reads.
- Templates: `availableInMacros` commands.

## Bundles

A **command bundle** (`CommandBundle`: id, name, description, default members) is the set of commands a kind of agent of the
application may be given. `CommandBundleService` (bean `CommandBundleServiceImpl`, declared by the application) keeps them:

- The application registers its bundles when it starts (`registerBundle`); the predicate of the bundle says which commands are in it
  by default.
- An extension that knows a bundle adds its own defaults in `onExtensionLoad` (`addDefaults(bundleId, predicate)`) and removes them
  in `onExtensionUnload`, so its commands join the bundle with it and leave with it. The defaults are kept by the bundle's id,
  whether or not a bundle of that id is registered: an extension that loads before the bundle is registered has its commands in
  it from the registration on, and they stay through `unregisterBundle` and a new `registerBundle` of the id.
- The administrator puts a command in or takes it out (`setChoice(bundleId, commandName, true/false)`; `null` gives the default
  back). The choices are kept in `AppSettings.commandBundles` (per bundle, per command name) and win over the defaults, also when the
  extension is installed again.
- `members(bundleId)` is the predicate of the bundle now (the choices read once): the filter the application applies to the commands
  it offers an agent, together with the agent's own list.
