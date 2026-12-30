---
label: AI providers
order: 700
covers:
  - src/main/java/com/github/enerccio/llm/commons/extensions/ExtensionAIFactory.java
  - src/main/java/com/github/enerccio/llm/commons/extensions/ExtensionAIForm.java
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/ExtensionAI.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/InferenceServices.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/InferenceSession.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/UsageContext.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/UnmeteredScope.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/ExtensionTokenizer.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/InferenceServicesImpl.java
  - src/main/java/com/github/enerccio/llm/commons/ui/dialogs/AIDialog.java
  - src/main/java/com/github/enerccio/llm/commons/utils/AITypes.java
verified: d5d5269
---

# AI providers

A plugin can bring a model API of its own. The user creates an AI of the type **Extension**, picks the plugin's
provider in the AI dialog, and the AI then works like an OpenAI-compatible one: it is shared, limited, gated and
counted. The extensions `google-genai` (Google Gen AI SDK), `anthropic` (Anthropic Java SDK) and `grok` (plain REST) of
[llm-vaadin-commons-extensions](https://github.com/Enerccio/llm-vaadin-commons-extensions) are worked examples.

```mermaid
flowchart LR
    Plugin["plugin<br/>ExtensionAIFactory"] -->|registerExtensionFactory| IS["InferenceServices"]
    Dialog["AIDialog<br/>type Extension"] -->|getExtensionFactories| IS
    Dialog -->|createForm| Form["ExtensionAIForm"]
    Form -->|apply| AI["ExtensionAI<br/>extensionId + settings"]
    Caller["the application"] -->|forAI| IS
    IS -->|createInferenceService| Plugin
    Plugin --> Svc["InferenceService<br/>(cached in the AI)"]
```

## The pieces

| Piece | |
|---|---|
| `AIType.EXTENSION` | The type of such an AI (stored as an ordinal: it stays the last value). |
| `ExtensionAI` (table `ais_extension`) | An `AI` with one column, `extensionId`. The provider's settings are `getSettings()`: the object under the key `extensionId` of the entity's dynamic attributes, so no migration is needed and it travels with the AI. |
| `ExtensionAIFactory` | What the plugin registers: `getExtensionId()`, `getName()`, `createInferenceService(ExtensionAI)`, `createForm(ExtensionAI)`, optionally `createTokenizerResolver()`. |
| `ExtensionAIForm` | The provider's settings in the AI dialog: `getComponent()`, `validate()`, `apply(ExtensionAI)`. |
| `InferenceServices` | `registerExtensionFactory` / `unregisterExtensionFactory`, `getExtensionFactory(id)`, `getExtensionFactories()`, `forAI`, `forAIOrThrow`. |

The extension id is stored in every AI of the provider and never changes: use the bundle's symbolic name.

## Registering

```java
@Configurable
public class MyExtension implements ApplicationExtension {

    @Autowired
    private InferenceServices inferenceServices;

    private MyFactory factory;

    @Override
    public void onExtensionLoad(Bundle bundle, OsgiService parentService, ExtensionService extensionService) {
        factory = new MyFactory(inferenceServices, parentService.createLogger(bundle));
        inferenceServices.registerExtensionFactory(factory);   // IllegalStateException when the id is taken
    }

    @Override
    public void onExtensionUnload(Bundle bundle, OsgiService parentService, ExtensionService extensionService) {
        inferenceServices.unregisterExtensionFactory(factory);
        factory.close();                                        // HTTP clients, threads
    }
}
```

## The settings form

`createForm` is called each time the user picks the provider, and when an AI of it is edited. The form reads the AI's
`getSettings()` and builds its fields. The dialog calls `validate()` before it saves or tests (the form tells the user
what is wrong), and `apply(ai)` on the AI it saves, or on a throw-away copy for **Test Connection**.

The general settings (name, context and response size, reasoning, connections, GPU lock) stay with the dialog; the
service reads them from the `AI` and the `Protocol`. The reasoning effort can be `ReasoningEffort.CUSTOM`, a text the user
types for an OpenAI-compatible model (`AI.getCustomReasoningEffort()`); a provider whose API takes fixed levels treats it
as its default (a `switch` over the effort needs a branch for it).

A provider that can limit the thinking overrides `supportsReasoningBudget()` of its factory, then the dialog offers the budget, and sends
`TokenLimits.reasoningTokens(ai, protocol)` when it is greater than 0.

**Secrets.** The attributes are not encrypted. Store an API key with `inferenceServices.protectSecret(key)` and read it
with `revealSecret` (`null` for a key of another installation). Never show a stored key: disable the field and offer a
reset.

## The inference service

`forAI` calls `createInferenceService(ai)` **once** and keeps the service in the AI; saving the AI drops it. Read the
settings in the constructor. Implement what the API can do and throw `UnsupportedOperationException` for the rest.

What the wrappers around a service already do: the connections of the AI (`GatedInferenceService`, with the GPU lock),
the listeners and the job log (`ObservedInferenceService`), the placement of parts of the request
(`PlacedInferenceService`: images before the text, function definitions in the text, merged roles; the payload a
service gets is a copy with them in place). So never rely on `forAI` returning your class:
`forAI(ai).unwrap(MyService.class)` reaches it.

What a service has to do itself:

| | |
|---|---|
| **Limits** | Call `AILimitService.check(ai, promptTokens, responseTokens)` at the start of `stream` and `infer`, in the caller's thread; it throws `InferenceException` (`NOT_AVAILABLE`, `LIMIT_REACHED`). |
| **Unmetered requests** | Read `UnmeteredScope.isActive()` once when the request starts: when true the application asks on its own account; skip the limit check and the usage record. |
| **The object of the request** | Read `UsageContext.current()` once when the request starts (the id the caller opened with `UsageContext.open(entity)`), and open it again around `UsageService.record` in your own threads, so the tokens count for that object too. |
| **Session id** | Call `InferenceServices.currentSessionId()` once in the caller's thread and send a non-null answer in the header `InferenceSession.HEADER` (`X-Session-ID`) with every round. |
| **Usage** | Call `UsageService.record(ai, prefill, generated)` once per request however it ends, with what the API reported (else `TokenizerService.countTokensApprox`). It needs the user: capture `ThreadCopyRequestAttributes.create()` in the caller's thread and record in `InRequestScope`. |
| **Errors** | Fail with `InferenceException` and the right `Type` (authentication, rate limit, context overflow, ...): each has a localized text and `InferenceErrors.describe` adds the provider's message. |
| **Callbacks** | `stream` hands chunks one at a time: `onChunk(controller, type, text)`, wait for `controller.continueInference()`, then `onCompletion()`. `ChunkType.REASONING` is the thinking. Check `callback.isDead()` and the `CancellationToken` between chunks and end with `onCancel()`; cancel the HTTP call itself when the token is cancelled. |
| **Rounds** | `round(payload, protocol, functions, callback)` is one request whose function calls are handed back to `onRound` (not made), with a `RoundUsage`; callers that drive their own tool loop (agents) need it. |
| **Functions** | With a `FunctionSet`, offer its definitions, run the calls with `FunctionSet.call(...)` (it gives the AI's connection back while they run), report each with `onFunctionCall`, ask again with the results, up to `MAX_FUNCTION_ROUNDS`. |
| **Tokens** | `countTokens` is called very often and also inside write transactions: never make a request per call. A provider with real tokenizers returns a `TokenizerResolver` from `createTokenizerResolver()` and calls `TokenizerService.countTokens(ai, text)`; `TokenizerService` counts approximately inside write transactions. |
| **Images** | Send the attachments of every message in the order it gives: `getAttachmentsBeforeText()`, the text, `getAttachmentsAfterText()`. |

## Tokenizers for OpenAI-compatible AIs

A plugin that is no provider can still bring a tokenizer: implement `ExtensionTokenizer` (`getId`, `getName`,
`countTokens(TokenizerKey, String)`, optionally `accepts(TokenizerKey)`) and register it with
`TokenizerService.registerTokenizer`. It is offered in the AI dialog (`ext:<id>`) and used only by the AIs whose user
chose it; it sees only the `TokenizerKey` (endpoint and model, never the API key). A failure falls back to the local
estimate.

## When the plugin is not loaded

The AI stays in the list (`AITypes.label` shows `Extension: <id>`) and works again when the plugin is back. In between
`forAI` returns `null`, `forAIOrThrow` throws `InferenceException` of the type `EXTENSION_UNAVAILABLE`, and the AI
dialog saves the general settings and leaves the plugin's settings untouched. Close what the services hold in
`onExtensionUnload` and let a closed service fail with `EXTENSION_UNAVAILABLE`.

## Packaging an SDK

A library only the plugin needs is embedded in the bundle (`maven-bundle-plugin`: `Embed-Dependency`,
`Embed-Transitive`). The framework boot-delegates to the application's class loader, so **a class the application has
wins over an embedded copy**: exclude what the application ships already (OkHttp, Jackson, Gson, slf4j) and compile
against it as `provided`.

## Testing a provider

`ExtensionAIFactory` can be tested without a plugin: register a fake factory in a `PlatformTestBase` test, create an
`ExtensionAI` and call `forAI`. A provider's own service is best tested against a small JDK `HttpServer` that streams
scripted answers.
