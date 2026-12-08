---
label: Templates
icon: code-square
order: 600
covers:
  - src/main/java/com/github/enerccio/llm/commons/domain/templates
  - src/main/java/com/github/enerccio/llm/commons/domain/service/TemplateService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/TemplateServiceImpl.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/LocalizedTemplateDescription.java
  - src/main/java/com/github/enerccio/llm/commons/domain/traits/TemplateDescriptionSource.java
verified: d5d5269
---

# Templates

Prompts are **Handlebars** templates (`com.github.jknack.handlebars`) that also understand **SillyTavern macros**, so
prompts and lore written for SillyTavern work as they are. `TemplateService` renders them:

```java
ValidationResult check = templateService.isValidTemplate(source, "system-prompt", ExampleData.class);
String prompt = templateService.processTemplate(source, "system-prompt", data);
```

`isValidTemplate` reports syntax errors and names that the data class does not know (`unknownNames`, shown as a
warning), for the editor of a prompt.

## Template data

The values of a render are a **`TemplateData`** subclass of the application: its bean properties are the template's
variables ({%{`{{instructions}}`}%}, {%{`{{character}}`}%}...), listed as hints in the UI with their descriptions
(`@LocalizedTemplateDescription(loc = L.X)` for keys of the library's `L`; an application declares its own description
annotation for its key enum, an element `loc` of that enum, marked `@TemplateDescriptionSource`).

```java
public class ExampleData extends TemplateData {
    private String instructions;

    @ExampleTemplateDescription(loc = E.DESC_INSTRUCTIONS)   // the application's annotation for its keys
    public String getInstructions() { return instructions; }
}
```

A property's own properties are read too ({%{`{{item.name}}`}%}: the getters of beans, maps, methods without arguments of the
JDK's types such as {%{`{{tags.size}}`}%}), never a method of an object of the application, a user, an AI, the configuration or
reflection (`GuardedValueResolver`, see [Security](security.md#what-else-is-guarded)): a template may come from somewhere else, and
what it renders goes to a model.

`TemplateData` itself implements the macros on top of a **`TemplateContext`**: the environment the macros are evaluated
against (the model and its limits, the messages so far, the instructions of the turn, variables, the clock). Templates that
share a context share their variables, so the templates of one request (a system prompt and the pieces it includes) are
given one context; `fork()` makes a copy.

The library knows no characters, scenes or summaries. The macros that need them ({%{`{{user}}`}%}, {%{`{{char}}`}%},
{%{`{{group}}`}%}, {%{`{{notChar}}`}%}, {%{`{{description}}`}%}, {%{`{{scenario}}`}%}, {%{`{{summary}}`}%},
{%{`{{closest-summary}}`}%}) are methods of `TemplateData` that render empty ({%{`{{group}}`}%} falls back to
{%{`{{char}}`}%}); the application's data class overrides them. When its templates know more, the application subclasses the
context too:

- `TemplateData.newContext()` returns the application's context for every new data object (and for
  `setTemplateContext(null)`);
- the context's `newInstance()` and `copyTo(copy)` keep its class and its fields in a `fork()`;
- `property(name)` gives its values as fallbacks of every template ({%{`{{instructions}}`}%} is the library's own),
  `describedProperties()` their descriptions for the hints of a field (`TemplateHints` reads them from a sample of the
  data class), and `extraPropertyHints()` more names with descriptions already in the user's language, for names that come
  from the application's extensions at run time (listed after the described ones).

`Macros.describe(signature, key)` replaces the description of a macro in the hints with the application's, for a macro
its objects give a meaning to (what {%{`{{char}}`}%} is for it).

## SillyTavern macros

`MacroTranslator` turns SillyTavern syntax into Handlebars before the render, so one render evaluates both:

- case-insensitive names ({%{`{{User}}`}%}), arguments {%{`{{macro::a::b}}`}%} and the legacy {%{`{{macro:arg}}`}%}, nesting
  ({%{`{{getvar::{{char}}_mood}}`}%});
- scoped macros ({%{`{{setvar name}}content{{/setvar}}`}%}), conditionals {%{`{{if cond}}...{{else}}...{{/if}}`}%}, comments
  {%{`{{// ...}}`}%}, escapes `\{\{...\}\}`;
- variable shorthands {%{`{{.local}}`}%}, {%{`{{$global}}`}%} with their operators (`=`, `++`, `+=`, `||=`, `??`, `==`, `<`, ...);
- {%{`{{trim}}`}%}, {%{`{{datetimeformat}}`}%} (moment.js patterns, `MomentFormat`), random and dice macros, expressions.

`Macros` is the registry: what is supported, with signatures and descriptions for the hints (`Macros.hints()`), and the
macros that only make sense in SillyTavern chats, which render empty so imported prompts don't leak raw macros. A name
that is not defined renders as `Error` (`MacroHelpers.MISSING_VALUE`).

**Variables** (`TemplateVariables`) have two scopes: *local* and *global*. What they follow is the application's
decision (it stores and loads them with its objects, `toJson`); values are strings, as in SillyTavern.

**Commands in templates.** {%{`{{command::name::argument}}`}%} runs a read-only command marked `availableInMacros`
([Commands](commands.md)) through a `CommandMacroRunner` the application gives the context; a render without one
leaves the macro empty.

The Handlebars data keys the helpers use are `llmc.templateData`, `llmc.literals` and `llmc.templateKey`.
