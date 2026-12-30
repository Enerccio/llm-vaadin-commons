---
label: Models and inference
icon: cpu
order: 750
covers:
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/AI.java
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/OpenAICompatible.java
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/ExtensionAI.java
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/Protocol.java
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/ChatCompletionProtocol.java
  - src/main/java/com/github/enerccio/llm/commons/domain/model/impl/Usage.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/InferenceService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/InferenceServices.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/AIGate.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/ModelScope.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/ModelReplacementService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/AILimitService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/UsageService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/TokenizerService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/ToolService.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/FunctionRegistry.java
  - src/main/java/com/github/enerccio/llm/commons/domain/service/inference
  - src/main/java/com/github/enerccio/llm/commons/domain/service/impl/inference
  - src/main/java/com/github/enerccio/llm/commons/domain/service/function
  - src/main/java/com/github/enerccio/llm/commons/domain/service/structured
  - src/main/java/com/github/enerccio/llm/commons/domain/service/tool
  - tools/ClaudeProxy.java
verified: 728e05c
---

# Models and inference

## AIs and protocols

An **`AI`** is a model server a user (or an administrator, for everyone) set up: `OpenAICompatible` (a base URI, a
model id, an encrypted API key) or `ExtensionAI` (a provider a plugin brings, see
[AI providers](extensions/ai-providers.md)). It also carries the number of **connections** (requests at once), an
optional GPU lock and, when shared, the limits of its users.

With reasoning on, an AI has a **reasoning effort** (`ReasoningEffort`: `NONE`, `LOW`, `MEDIUM`, `HIGH`, `CUSTOM`). An
OpenAI-compatible AI sends it as `reasoning_effort` in lower case; with `CUSTOM` it sends the AI's custom text
(`getCustomReasoningEffort()`, an extended attribute) exactly as written, for a model whose chat template takes other values
(`xhigh`, `off`...), and nothing when that text is empty. A `reasoning_effort` in the AI's additional parameters takes
precedence over both. `isReasoningBudgetEnabled()` and `getReasoningTokenBudget()` limit how many tokens the model may think;
`TokenLimits.reasoningTokens(ai, protocol)` gives the budget of a request, always lower than the response size, 0 for no limit.

Whether the thinking of an earlier answer goes back to the model is the AI's `ReasoningPassthrough` (`NONE`, `TOOL_CALLS`,
`ALWAYS`, OpenAI-compatible AIs only). `AI.sendsReasoning(message)` tells it for one message: whoever estimates the tokens of a
conversation counts `message.getReasoning()` when it is true.

A **`Protocol`** (`ChatCompletionProtocol`) is how requests are made: sampling, the maximum of generated tokens,
reasoning, structured output, merging subsequent roles. An application picks the protocol per request.

`AIService` and `ProtocolService` are the services; who may create AIs is the permission `CREATE_AI`
([Security](security.md#permissions)).

## Making a request

`InferenceServices.forAI(ai)` gives the `InferenceService` of an AI, wrapped so that every request goes through the
gate, the limits, the usage count and the job log. `forAI` returns `null` for an extension AI whose plugin is not
loaded; `forAIOrThrow` fails instead.

The payload is a list of `LLMChatMessage`s (`domain.service.inference`: a role `LLMRole`, text, `LLMAttachment` images,
`LLMToolCall`s; `LLMChatMessage.of(role, text)`, `ofToolCalls`, `ofToolResult`).

```java
InferenceService service = inferenceServices.forAIOrThrow(ai);

List<LLMChatMessage> payload = List.of(
        LLMChatMessage.of(LLMRole.SYSTEM, "You are a careful editor."),
        LLMChatMessage.of(LLMRole.USER, text));

CancellationToken token = service.stream(payload, protocol, new InferenceService.InferenceAsyncCallback() {
    public void onChunk(InferenceAsyncController c, InferenceService.ChunkType type, String chunk) { /* append */ }
    public void onCompletion() { /* done */ }
    public void onCancel() { }
    public void onError(Throwable e) { /* show */ }
    public boolean isDead() { return ui.isClosing(); }
});
```

| Method | |
|---|---|
| `stream(payload, protocol, callback)` | Streams chunks (`ChunkType.RESPONSE`, `REASONING`). `isDead()` stops the request when the page is gone. |
| `infer(payload, protocol, callback)` | The whole answer at once (`onResult(text, schemaCheck)`). |
| `infer(payload, Type.class, callback)` | Structured output: the answer is parsed into the type, its JSON schema is sent (`domain.service.structured`). |
| `countTokens`, `countTokensApprox` | Token counts for budgets. |
| `getModels`, `testConnection` | For the settings dialog. |

Never call a model inside a transaction or on the UI thread: run it on a worker with the request copied
([Architecture](architecture.md#threads-and-push)) and push the results with `ui.access`.

## The gate, limits and usage

- **`AIGate`**: an AI has a number of connections; every request takes a place, the requests above it wait in order
  (one queue per AI, shared by all users). A place is one request in flight: it is given back while a function the
  model called runs. `onWaiting(ahead)` tells the caller its position.
- **`AILimitService`**: an administrator sets per-user limits of a shared AI (`UNLIMITED`, `TOKEN_LIMIT` with a reset
  period, `NOT_AVAILABLE`), stored in the AI. Before each request the inference service takes a **hold**
  (`hold(ai, promptTokens, reservedTokens)`): the check and the reservation in one step, so parallel requests of a user
  count each other's holds and can't all pass against the same rest of the limit. A hold is the prompt tokens plus half
  the reserved response (`HELD_RESPONSE_SHARE`; answers are usually far shorter than their budget, what goes over is
  counted for real); it is closed once the first round recorded its usage, or failed, and expires after 15 minutes when
  a path never closed it. The holds are in memory (nothing runs across a restart). `check` stays for callers that hold
  nothing (the extension AIs use it). The reset is lazy (when the period changed since the last use).
- **`UsageService`**: one `Usage` row per AI and user counts the prefill and generated tokens, also of the current
  period (added in SQL, so parallel requests lose nothing).
- **Session id**: `InferenceServices.currentSessionId()` is a stable, derived id of the user and the kind of work
  (`Configuration.hmac`), sent to the model server so that a proxy can keep a cache slot per conversation.

## Replacing a model

`ReplaceModelDialog` puts another model everywhere the current user uses the first one. The work is in `ModelReplacementService`:
`getScopes()`, `findUses(ai)` and `replace(from, to, scopeIds)`, which returns how many references were replaced. All areas are changed
in one transaction, an exception takes back everything.

An area is a `ModelScope` bean: an id, a name and a help text for its checkbox, `replace(ModelReplacement)` and, when only the area knows
it, `findUses` (for example an agent that waits for the user). The library has `ExtensionModelScope`, which calls every
[replacer of an extension](extensions/index.md); an application declares one bean per area of its own, in the order of
the checkboxes:

```xml
<bean class="com.github.enerccio.llm.commons.extensions.ModelReplacers" />
<bean class="com.example.app.ProjectModelScope" />
<bean class="com.github.enerccio.llm.commons.domain.service.impl.ExtensionModelScope" />
<bean class="com.github.enerccio.llm.commons.domain.service.impl.ModelReplacementServiceImpl" />
```

A scope changes only what the current user owns (a shared model is used by others too) and saves with `saveWithoutModification`, so the
dates of the last change stay.

A model in use is refused with `ModelInUseException`: a request is on its way to it or waits at the gate, a run that asked it
(`Run.isUsingModel`) still works, or a scope reports a use. What another user does with a shared model is not named.

## Tokenizers

`TokenizerService` counts tokens with the tokenizer chosen for an AI (`getChoices`, `suggestChoice`, `probe` to compare
them on a text); images are counted with `countImageTokens`. Plugins add tokenizers (`registerTokenizer`).

A tokenizer may ask the model's server, which can load the model first and keep the caller waiting for minutes. Work that
can be stopped binds its `CancellationToken` to its thread (`token.bind()`, closed when the work is done; found with
`CancellationToken.current()`): then `countTokens` waits for the server on a virtual thread, and a cancel ends the wait
at once with the local estimate and interrupts the count, which drops its connection. Once the token is cancelled the
server is not asked again, and the chosen tokenizer stays chosen (a stop is not its failure). An interrupt of the
thread that counts does the same: the count ends with the local estimate, the thread stays interrupted.

## Functions and tools

A model can call functions. They are the `@LLMFunction` methods of an interface (parameters `@LLMParam`, nested types
`@LLMField` / `@LLMSchema`); `InferenceServices.getFunctionRegistry()` compiles an interface once and
`bind(Type.class, implementation)` gives a `FunctionSet` to pass with the request. The calls run between rounds;
`onFunctionCall` reports each.

`ToolService` lets plugins offer **suites of tools** without knowing each other: a suite registers a `ToolProvider`
under its bundle and a key; a caller shows them with the `ToolSelectionButton`, keeps the user's `ToolSelection` and
turns it into functions with `resolve`. The providers of a bundle go away when it is unloaded.

## GPU locks

An AI and a plugin backend that share one GPU take a GPU lock per job. See [GPU locks](gpu-locks.md).

## Claude in development

`tools/ClaudeProxy.java` (one file, JDK only, no build) is an OpenAI-compatible server on `http://127.0.0.1:8099/v1` whose
answers come from the `claude` command line tool, logged in as you: one `claude -p` per request, in an empty folder, with
no tools, MCP servers, settings or session. A dev run of an application uses it as an ordinary OpenAI-compatible AI with
that base URI, any API key and one of the models it lists.

```sh
java tools/ClaudeProxy.java                                   # models haiku, sonnet, opus; default haiku
java tools/ClaudeProxy.java --port 8099 --model sonnet --models haiku,sonnet --timeout-minutes 10 --max-body-mb 64 --claude /path/to/claude
```

The conversation is flattened into one user message (the tool takes no earlier assistant turns; a last assistant
message asks for its continuation). Streaming, `response_format` and `reasoning_effort` (`--effort`) work. Function
calls are **emulated**: the functions are described in the system prompt and the model answers with a `<tool_calls>`
block that comes back as OpenAI `tool_calls`; such requests are not streamed. A block with unbalanced brackets is
repaired, and after a round of results the model is reminded of the format. Images (`image_url` parts with a base64
`data:` URL) go with the user message through `--input-format stream-json`; mark the AI Multimodal to send them. Sampling settings (temperature, stop,
max tokens...) have no equivalent and are ignored. One request at a time. A development tool only: never part of a
release, and what an application sends through it goes to Anthropic.

A `claude` that has not ended after `--timeout-minutes` (a fraction is allowed) is stopped, also when it does not read
its prompt, and the request fails. A request that fails before anything was answered (the tool does not start, ends with
an error or is stopped) gets a 502 with the cause. A stream that fails after text was sent ends with an `error` object
(`data: {"error": {"message": ..., "type": "upstream_error"}}`) in place of the finish reason and `[DONE]`.

The server listens on 127.0.0.1 and serves programs, not web pages: a request with an `Origin` header gets 403, a POST
whose `Content-Type` is not `application/json` 415, and a body over `--max-body-mb` megabytes (64 by default; images
come as data URLs) 413.
