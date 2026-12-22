import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A development-only OpenAI-compatible server whose answers come from the {@code claude} command line tool, so a dev run of the
 * application can use Claude (Haiku, Sonnet...) as an ordinary OpenAI-compatible AI. Single file, JDK only:
 *
 * <pre>
 *   java tools/ClaudeProxy.java                                  # http://127.0.0.1:8099/v1, models haiku, sonnet, opus
 *   java tools/ClaudeProxy.java --port 8099 --model haiku --models haiku,sonnet --timeout-minutes 10 --max-body-mb 64 --claude /path/to/claude
 * </pre>
 *
 * In the application: an OpenAI-compatible AI with the base URI {@code http://127.0.0.1:8099/v1}, any API key, and one of the
 * models of {@code /v1/models} (the model id is passed to {@code claude --model}).
 * <p>
 * Each request runs {@code claude -p} once, in an empty folder, with the system messages as its system prompt (the tool's own is
 * replaced), no tools, no MCP servers, no settings, skills or CLAUDE.md, no session. What maps and what does not:
 * <ul>
 * <li>The conversation is <b>flattened</b> into one user message (the tool takes no earlier assistant turns): one user message goes
 * as it is, a longer history as a transcript. A last assistant message (a continuation) asks for the continuation only.</li>
 * <li>{@code stream: true} streams the text as it comes ({@code stream-json}); the usage chunk follows when asked for.</li>
 * <li>{@code response_format} (json_schema, json_object) goes with {@code --json-schema}.</li>
 * <li><b>Images</b> ({@code image_url} parts with a base64 {@code data:} URL, in any message) go with the user message, before its
 * text, through {@code --input-format stream-json}; the text marks where each was.</li>
 * <li><b>Function calling is emulated</b>: the functions are described in the system prompt and the model answers with a
 * {@code <tool_calls>} block (a JSON array of name and arguments) when it wants them run; they come back as OpenAI
 * {@code tool_calls} ({@code finish_reason: tool_calls}), the {@code tool} results go into the next transcript. Not a
 * {@code --json-schema}: with it the model tries a native tool call first. A request with functions is not streamed (the
 * answer is needed whole to know whether it is a call); it is less sure than a native API.</li>
 * <li>{@code reasoning_effort} goes to {@code --effort}. Sampling settings (temperature, top_p, stop, penalties, max tokens...)
 * have no equivalent and are ignored (logged once).</li>
 * </ul>
 * One request at a time (the others wait). A tool that has not ended after {@code --timeout-minutes} (a fraction is allowed) is
 * stopped, whether it is answering, thinking or not reading its prompt, and the request fails. A request that fails before
 * anything was answered (the tool does not start, ends with an error, is stopped) is answered with 502 and the cause; a stream
 * that fails after text was sent ends with an {@code error} object in place of the finish reason and {@code [DONE]}.
 * <p>
 * Listens on 127.0.0.1 only, and serves programs, not web pages: a request with an {@code Origin} header is refused (403), a
 * POST has to be {@code application/json} (415) and at most {@code --max-body-mb} large (413; 64 by default, images come as
 * data URLs). Runs on the login of the {@code claude} tool: keep it a local development tool (a subscription's terms may limit
 * powering another application with it), never part of the product.
 */
public class ClaudeProxy {

    private static final Set<String> IGNORED = Set.of("temperature", "top_p", "top_k", "min_p", "max_tokens", "max_completion_tokens",
            "stop", "presence_penalty", "frequency_penalty", "repetition_penalty", "seed", "logit_bias", "logprobs", "top_logprobs", "n");
    private static final String CALLS_OPEN = "<tool_calls>";
    private static final String CALLS_CLOSE = "</tool_calls>";
    private static final Set<String> EFFORTS = Set.of("low", "medium", "high", "xhigh", "max");

    private final String claude;
    private final String defaultModel;
    private final List<String> models;
    private final long timeoutMillis;
    private final int maxBodyBytes;
    private final Path workDir;
    private final Semaphore slot = new Semaphore(1, true);
    private final Set<String> warned = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "claude-watchdog");
        t.setDaemon(true);
        return t;
    });

    ClaudeProxy(String claude, String defaultModel, List<String> models, long timeoutMillis, int maxBodyBytes, Path workDir) {
        this.claude = claude;
        this.defaultModel = defaultModel;
        this.models = models;
        this.timeoutMillis = timeoutMillis;
        this.maxBodyBytes = maxBodyBytes;
        this.workDir = workDir;
    }

    public static void main(String[] args) throws Exception {
        int port = 8099;
        String claude = "claude", model = "haiku";
        List<String> models = List.of("haiku", "sonnet", "opus");
        double timeout = 10;
        long maxBodyMb = 64;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--port" -> port = Integer.parseInt(args[++i]);
                case "--claude" -> claude = args[++i];
                case "--model" -> model = args[++i];
                case "--models" -> models = List.of(args[++i].split(","));
                case "--timeout-minutes" -> timeout = Double.parseDouble(args[++i]);
                case "--max-body-mb" -> maxBodyMb = Long.parseLong(args[++i]);
                default -> {
                    System.err.println("usage: java tools/ClaudeProxy.java [--port 8099] [--model haiku] [--models haiku,sonnet,opus]"
                            + " [--timeout-minutes 10] [--max-body-mb 64] [--claude PATH]");
                    System.exit(2);
                }
            }
        }
        // an empty folder, so the tool finds no CLAUDE.md, settings or project files
        Path workDir = Files.createTempDirectory("claude-proxy");
        ClaudeProxy proxy = new ClaudeProxy(claude, model, models, Math.max(1L, Math.round(timeout * 60_000)),
                (int) Math.min(Math.max(1L, maxBodyMb) * 1024 * 1024, Integer.MAX_VALUE - 16), workDir);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 16);
        server.createContext("/", proxy::handle);
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();
        log("listening on http://127.0.0.1:" + port + "/v1, models " + models + " (default " + model + "), folder " + workDir);
    }

    // ------------------------------------------------------------------ HTTP

    private void handle(HttpExchange exchange) {
        try (exchange) {
            try {
                route(exchange);
            } catch (Exception e) {
                log("request failed: " + e);
                if (exchange.getResponseCode() == -1) {
                    // nothing was answered yet (the tool did not start, its pipe broke): the client gets the cause
                    try {
                        sendError(exchange, 502, "claude: " + (e.getMessage() != null ? e.getMessage() : e.toString()));
                    } catch (IOException ignored) {
                        // the client went away
                    }
                }
            }
        }
    }

    private void route(HttpExchange exchange) throws Exception {
        String path = exchange.getRequestURI().getPath().replaceAll("/+$", "");
        String method = exchange.getRequestMethod();
        if (exchange.getRequestHeaders().getFirst("Origin") != null) {
            // a script of a web page open in a browser on this machine: never a client of this tool
            sendError(exchange, 403, "requests with an Origin header (from a web page) are not served");
        } else if (method.equals("GET") && path.endsWith("/models")) {
            sendModels(exchange);
        } else if (method.equals("POST") && path.endsWith("/chat/completions")) {
            String type = exchange.getRequestHeaders().getFirst("Content-Type");
            if (type == null || !type.split(";")[0].strip().equalsIgnoreCase("application/json")) {
                sendError(exchange, 415, "the Content-Type has to be application/json");
                return;
            }
            String tooLarge = "the request is larger than " + maxBodyBytes + " bytes (--max-body-mb)";
            String length = exchange.getRequestHeaders().getFirst("Content-Length");
            if (length != null && length.matches("\\d{1,18}") && Long.parseLong(length) > maxBodyBytes) {
                sendError(exchange, 413, tooLarge);
                return;
            }
            byte[] body = exchange.getRequestBody().readNBytes(maxBodyBytes + 1);
            if (body.length > maxBodyBytes) {
                sendError(exchange, 413, tooLarge);
                return;
            }
            Object parsed;
            try {
                parsed = Json.parse(new String(body, StandardCharsets.UTF_8));
            } catch (RuntimeException e) {
                sendError(exchange, 400, "invalid JSON: " + e.getMessage());
                return;
            }
            if (!(parsed instanceof Map<?, ?>)) {
                sendError(exchange, 400, "the request is not a JSON object");
                return;
            }
            slot.acquireUninterruptibly();
            try {
                complete(exchange, map(parsed));
            } finally {
                slot.release();
            }
        } else {
            sendError(exchange, 404, "no route " + method + " " + path);
        }
    }

    private void sendModels(HttpExchange exchange) throws IOException {
        List<Object> data = new ArrayList<>();
        for (String model : models) {
            data.add(obj("id", model, "object", "model", "created", 0L, "owned_by", "claude-cli"));
        }
        sendJson(exchange, 200, obj("object", "list", "data", data));
    }

    // ------------------------------------------------------------------ chat completions

    /** What one request asks for, flattened for the tool. */
    /** The request as the tool takes it; the images (Anthropic content blocks) go with the user message, before its text. */
    private record Prompt(String system, String user, String schema, List<String> functionNames, String effort,
                          List<Map<String, Object>> images) {
    }

    private void complete(HttpExchange exchange, Map<String, Object> request) throws Exception {
        String model = request.get("model") instanceof String m && !m.isBlank() ? m : defaultModel;
        boolean stream = Boolean.TRUE.equals(request.get("stream"));
        boolean includeUsage = request.get("stream_options") instanceof Map<?, ?> so && Boolean.TRUE.equals(so.get("include_usage"));
        for (String key : request.keySet()) {
            if (IGNORED.contains(key) && warned.add(key)) {
                log("ignoring '" + key + "' (the claude tool has no such setting; logged once)");
            }
        }
        Prompt prompt = prompt(request);
        String id = "chatcmpl-" + UUID.randomUUID().toString().replace("-", "");
        long start = System.currentTimeMillis();
        if (stream && prompt.schema() == null && prompt.functionNames().isEmpty()) {
            streamText(exchange, model, prompt, id, includeUsage, start);
            return;
        }
        Run run = runJson(model, prompt);
        if (run.error() != null) {
            log(model + " failed after " + seconds(start) + ": " + run.error());
            sendError(exchange, 502, "claude: " + run.error());
            return;
        }
        String content = run.text();
        List<Object> calls = List.of();
        if (!prompt.functionNames().isEmpty()) {
            calls = toolCalls(run.text(), prompt.functionNames());
            if (!calls.isEmpty()) {
                // the text next to the block is mostly the model talking about the calls: the calls alone
                content = null;
            }
        } else if (prompt.schema() != null && run.structured() != null) {
            content = Json.write(run.structured());
        }
        String finish = calls.isEmpty() ? finishReason(run.stopReason()) : "tool_calls";
        log(model + (prompt.schema() != null ? " json" : "") + (calls.isEmpty() ? "" : " calls=" + calls.size()) + " in=" + run.promptTokens()
                + " out=" + run.completionTokens() + " " + seconds(start) + " " + dollars(run.cost()));
        if (stream) {
            startStream(exchange);
            OutputStream out = exchange.getResponseBody();
            Map<String, Object> delta = new LinkedHashMap<>();
            delta.put("role", "assistant");
            if (content != null && !content.isEmpty()) {
                delta.put("content", content);
            }
            if (!calls.isEmpty()) {
                List<Object> deltas = new ArrayList<>();
                for (int i = 0; i < calls.size(); i++) {
                    Map<String, Object> call = new LinkedHashMap<>(map(calls.get(i)));
                    call.put("index", (long) i);
                    deltas.add(call);
                }
                delta.put("tool_calls", deltas);
            }
            event(out, chunk(id, model, delta, null));
            endStream(out, id, model, finish, includeUsage ? usage(run.promptTokens(), run.completionTokens(), run.cachedTokens()) : null);
        } else {
            Map<String, Object> message = new LinkedHashMap<>();
            message.put("role", "assistant");
            message.put("content", content);
            message.put("refusal", null);
            if (!calls.isEmpty()) {
                message.put("tool_calls", calls);
            }
            Map<String, Object> choice = obj("index", 0L, "message", message, "finish_reason", finish, "logprobs", null);
            sendJson(exchange, 200, obj("id", id, "object", "chat.completion", "created", now(), "model", model,
                    "choices", List.of(choice), "usage", usage(run.promptTokens(), run.completionTokens(), run.cachedTokens())));
        }
    }

    /** The streamed text of a request with no schema and no functions: the deltas of the tool as they come. */
    private void streamText(HttpExchange exchange, String model, Prompt prompt, String id, boolean includeUsage, long start) throws Exception {
        Tool tool = start(model, prompt, true);
        Process process = tool.process();
        StringBuilder err = tool.err();
        ScheduledFuture<?> kill = tool.kill();
        OutputStream out = null;
        Map<String, Object> result = null;
        String stopReason = null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                Map<String, Object> message;
                try {
                    message = map(Json.parse(line));
                } catch (RuntimeException e) {
                    continue;
                }
                Object type = message.get("type");
                if ("result".equals(type)) {
                    result = message;
                } else if ("stream_event".equals(type) && message.get("event") instanceof Map<?, ?> event) {
                    if ("message_delta".equals(event.get("type")) && event.get("delta") instanceof Map<?, ?> d && d.get("stop_reason") instanceof String s) {
                        stopReason = s;
                    }
                    if (!"content_block_delta".equals(event.get("type")) || !(event.get("delta") instanceof Map<?, ?> delta)) {
                        continue;
                    }
                    Map<String, Object> chunkDelta = new LinkedHashMap<>();
                    if ("text_delta".equals(delta.get("type")) && delta.get("text") instanceof String text) {
                        chunkDelta.put("content", text);
                    } else if ("thinking_delta".equals(delta.get("type")) && delta.get("thinking") instanceof String thinking) {
                        chunkDelta.put("reasoning_content", thinking);
                    } else {
                        continue;
                    }
                    if (out == null) {
                        startStream(exchange);
                        out = exchange.getResponseBody();
                        chunkDelta.put("role", "assistant");
                    }
                    try {
                        event(out, chunk(id, model, chunkDelta, null));
                    } catch (IOException e) {
                        // the client went away: stop the tool too
                        process.destroyForcibly();
                        log(model + " stream closed by the client after " + seconds(start));
                        return;
                    }
                }
            }
        } finally {
            kill.cancel(false);
        }
        process.waitFor(30, TimeUnit.SECONDS);
        String error = result == null ? "no result, " + tool.ended(err.toString().strip())
                : Boolean.TRUE.equals(result.get("is_error")) ? String.valueOf(result.get("result")) : null;
        if (error != null && out == null) {
            log(model + " failed after " + seconds(start) + ": " + error);
            sendError(exchange, 502, "claude: " + error);
            return;
        }
        if (error != null) {
            // text was sent already: the stream ends with an error object, without a finish reason and [DONE], so the
            // client reports a failed answer and not a whole one
            log(model + " stream failed after " + seconds(start) + ": " + error);
            event(out, error(502, "claude: " + error));
            return;
        }
        if (out == null) {
            startStream(exchange);
            out = exchange.getResponseBody();
            event(out, chunk(id, model, obj("role", "assistant", "content", ""), null));
        }
        Usage usage = Usage.of(result);
        log(model + " stream in=" + usage.prompt() + " out=" + usage.completion() + " " + seconds(start) + " " + dollars(usage.cost()));
        endStream(out, id, model, finishReason(stopReason != null ? stopReason : result != null ? (String) result.get("stop_reason") : null),
                includeUsage ? usage(usage.prompt(), usage.completion(), usage.cached()) : null);
    }

    // ------------------------------------------------------------------ the claude tool

    private record Run(String text, Object structured, String stopReason, long promptTokens, long completionTokens, long cachedTokens,
                       double cost, String error) {
    }

    private record Usage(long prompt, long completion, long cached, double cost) {
        static Usage of(Map<String, Object> result) {
            if (result == null || !(result.get("usage") instanceof Map<?, ?> u)) {
                return new Usage(0, 0, 0, 0);
            }
            long cached = num(u.get("cache_read_input_tokens"));
            long prompt = num(u.get("input_tokens")) + num(u.get("cache_creation_input_tokens")) + cached;
            double cost = result.get("total_cost_usd") instanceof Number n ? n.doubleValue() : 0;
            return new Usage(prompt, num(u.get("output_tokens")), cached, cost);
        }
    }

    private Run runJson(String model, Prompt prompt) throws Exception {
        Tool tool = start(model, prompt, false);
        Process process = tool.process();
        StringBuilder err = tool.err();
        ScheduledFuture<?> kill = tool.kill();
        String out;
        try {
            out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            process.waitFor(30, TimeUnit.SECONDS);
        } finally {
            kill.cancel(false);
        }
        Map<String, Object> result;
        try {
            String json = out.strip();
            if (!prompt.images().isEmpty()) {
                // stream-json: the result is the last line
                json = json.substring(json.lastIndexOf('\n') + 1);
            }
            result = map(Json.parse(json));
        } catch (RuntimeException e) {
            return new Run(null, null, null, 0, 0, 0, 0, tool.ended((err + out).strip()));
        }
        if (Boolean.TRUE.equals(result.get("is_error"))) {
            return new Run(null, null, null, 0, 0, 0, 0, String.valueOf(result.get("result")));
        }
        Usage usage = Usage.of(result);
        String text = result.get("result") instanceof String s ? s.strip() : "";
        return new Run(text, result.get("structured_output"), (String) result.get("stop_reason"), usage.prompt(), usage.completion(),
                usage.cached(), usage.cost(), null);
    }

    /**
     * A started tool: its process, what it wrote to the standard error so far, the watchdog that stops it after the timeout
     * and whether the watchdog did.
     */
    private record Tool(Process process, StringBuilder err, ScheduledFuture<?> kill, AtomicBoolean timedOut) {
        /** How it ended, with what it said (the standard error, an output that is no result). */
        String ended(String said) {
            return (timedOut.get() ? "stopped after the timeout" : "exit " + exitOf(process)) + (said.isEmpty() ? "" : ": " + said);
        }
    }

    /**
     * Starts the tool. The watchdog and the reader of the standard error run from the start, and the prompt is written on a
     * thread of its own: a tool that does not read its input, or stops reading it, is stopped by the watchdog like one that
     * never answers.
     */
    private Tool start(String model, Prompt prompt, boolean stream) throws IOException {
        List<String> command = new ArrayList<>(List.of(claude, "-p", "--model", model, "--tools", "", "--strict-mcp-config",
                "--no-session-persistence", "--disable-slash-commands", "--setting-sources", ""));
        boolean images = !prompt.images().isEmpty();
        if (stream) {
            command.addAll(List.of("--output-format", "stream-json", "--include-partial-messages", "--verbose"));
        } else if (images) {
            // images go in as a stream-json message, which needs stream-json out: the result is its last line
            command.addAll(List.of("--output-format", "stream-json", "--verbose"));
        } else {
            command.addAll(List.of("--output-format", "json"));
        }
        if (images) {
            command.addAll(List.of("--input-format", "stream-json"));
        }
        if (prompt.schema() != null) {
            command.addAll(List.of("--json-schema", prompt.schema()));
        }
        // always a system prompt of the request's own, or the tool would use its own (thousands of tokens about coding); a file,
        // not an argument: a system prompt with a lorebook can be long
        Path file = workDir.resolve("system-prompt.txt");
        Files.writeString(file, prompt.system().isBlank() ? "You are a helpful assistant." : prompt.system(), StandardCharsets.UTF_8);
        command.addAll(List.of("--system-prompt-file", file.toString()));
        if (prompt.effort() != null) {
            command.addAll(List.of("--effort", prompt.effort()));
        }
        byte[] input;
        if (images) {
            List<Object> content = new ArrayList<>(prompt.images());
            content.add(obj("type", "text", "text", prompt.user()));
            input = (Json.write(obj("type", "user", "message", obj("role", "user", "content", content))) + "\n")
                    .getBytes(StandardCharsets.UTF_8);
        } else {
            input = prompt.user().getBytes(StandardCharsets.UTF_8);
        }
        Process process = new ProcessBuilder(command).directory(workDir.toFile()).start();
        AtomicBoolean timedOut = new AtomicBoolean();
        ScheduledFuture<?> kill = watchdog.schedule(() -> {
            timedOut.set(true);
            // its children too: one that outlives it would keep the output open
            process.descendants().forEach(ProcessHandle::destroyForcibly);
            process.destroyForcibly();
        }, timeoutMillis, TimeUnit.MILLISECONDS);
        StringBuilder err = drain(process);
        Thread writer = new Thread(() -> {
            try (OutputStream in = process.getOutputStream()) {
                in.write(input);
            } catch (IOException e) {
                // the tool ended or closed its input before it read everything: its exit and standard error say why
            }
        }, "claude-stdin");
        writer.setDaemon(true);
        writer.start();
        return new Tool(process, err, kill, timedOut);
    }

    /** Reads the standard error aside, so a full pipe never stops the tool. */
    private static StringBuilder drain(Process process) {
        StringBuilder err = new StringBuilder();
        Thread reader = new Thread(() -> {
            try {
                String text = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
                synchronized (err) {
                    err.append(text);
                }
            } catch (IOException ignored) {
            }
        }, "claude-stderr");
        reader.setDaemon(true);
        reader.start();
        return err;
    }

    private static String exitOf(Process process) {
        return process.isAlive() ? "running" : String.valueOf(process.exitValue());
    }

    // ------------------------------------------------------------------ flattening

    private Prompt prompt(Map<String, Object> request) {
        List<Map<String, Object>> messages = new ArrayList<>();
        if (request.get("messages") instanceof List<?> list) {
            for (Object m : list) {
                if (m instanceof Map<?, ?> message) {
                    messages.add(map(message));
                }
            }
        }
        StringBuilder system = new StringBuilder();
        List<Map<String, Object>> rest = new ArrayList<>();
        for (Map<String, Object> message : messages) {
            String role = String.valueOf(message.get("role"));
            if (role.equals("system") || role.equals("developer")) {
                append(system, text(message.get("content")));
            } else {
                rest.add(message);
            }
        }

        String schema = null;
        if (request.get("response_format") instanceof Map<?, ?> format) {
            if ("json_schema".equals(format.get("type")) && format.get("json_schema") instanceof Map<?, ?> js && js.get("schema") != null) {
                schema = Json.write(js.get("schema"));
            } else if ("json_object".equals(format.get("type"))) {
                schema = "{\"type\":\"object\"}";
            }
        }

        List<String> functionNames = new ArrayList<>();
        boolean toolsOff = "none".equals(request.get("tool_choice"));
        if (request.get("tools") instanceof List<?> tools && !tools.isEmpty() && !toolsOff) {
            if (schema != null) {
                if (warned.add("tools+schema")) {
                    log("a request with both functions and a response_format: the functions are left out (logged once)");
                }
            } else {
                StringBuilder section = new StringBuilder("# Functions\n\nYou have no tools of your own in this conversation. The caller"
                        + " can run these functions for you:\n");
                for (Object tool : tools) {
                    if (tool instanceof Map<?, ?> t && t.get("function") instanceof Map<?, ?> f && f.get("name") instanceof String name) {
                        functionNames.add(name);
                        section.append("\n- ").append(name);
                        if (f.get("description") instanceof String d && !d.isBlank()) {
                            section.append(": ").append(d.strip());
                        }
                        if (f.get("parameters") != null) {
                            section.append("\n  Arguments (JSON schema): ").append(Json.write(f.get("parameters")));
                        }
                    }
                }
                section.append("\n\nTo have functions run, answer with nothing but this block, a JSON array with one item per call:\n"
                        + CALLS_OPEN + "\n[{\"name\": \"<function>\", \"arguments\": {...}}]\n" + CALLS_CLOSE
                        + "\nThe caller runs them and sends you the results in the next message. Otherwise answer normally, without the block.");
                append(system, section.toString());
            }
        }

        String user;
        if (rest.size() == 1 && "user".equals(rest.get(0).get("role"))) {
            user = text(rest.get(0).get("content"));
        } else {
            user = transcript(rest);
            if (!functionNames.isEmpty() && !rest.isEmpty() && "tool".equals(rest.getLast().get("role"))) {
                // after the results the model tends to write its next calls in some other shape: the format once more
                user += "\n\n[To have more functions run, answer with nothing but the " + CALLS_OPEN + " block (a JSON array of"
                        + " {\"name\", \"arguments\"}), closed by " + CALLS_CLOSE + "; otherwise answer the user.]";
            }
        }
        String systemText = system.toString();
        if (user.isBlank()) {
            // a request with a system message only: the tool needs an input, so the instructions are the input
            user = systemText;
            systemText = "";
        }

        String effort = null;
        if (request.get("reasoning_effort") instanceof String e) {
            String value = e.equals("minimal") ? "low" : e;
            if (EFFORTS.contains(value)) {
                effort = value;
            }
        }
        List<Map<String, Object>> images = new ArrayList<>();
        for (Map<String, Object> message : rest) {
            images.addAll(images(message.get("content")));
        }
        return new Prompt(systemText, user, schema, functionNames, effort, images);
    }

    /** A history of several turns as one message: who said what, the function calls and their results, the last turn at the end. */
    private static String transcript(List<Map<String, Object>> messages) {
        Map<String, String> callNames = new HashMap<>();
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> message : messages) {
            String role = String.valueOf(message.get("role"));
            String content = text(message.get("content"));
            switch (role) {
                case "assistant" -> {
                    if (!content.isBlank()) {
                        append(sb, "[Your previous answer]\n" + content);
                    }
                    if (message.get("tool_calls") instanceof List<?> calls) {
                        for (Object c : calls) {
                            if (c instanceof Map<?, ?> call && call.get("function") instanceof Map<?, ?> f) {
                                String name = String.valueOf(f.get("name"));
                                if (call.get("id") instanceof String callId) {
                                    callNames.put(callId, name);
                                }
                                append(sb, "[You had the function " + name + " run with the arguments " + f.get("arguments") + "]");
                            }
                        }
                    }
                }
                case "tool" -> {
                    String name = message.get("tool_call_id") instanceof String callId ? callNames.getOrDefault(callId, callId) : "?";
                    append(sb, "[The result of the function " + name + "]\n" + content);
                }
                default -> append(sb, "[User]\n" + content);
            }
        }
        if (!messages.isEmpty() && "assistant".equals(messages.getLast().get("role")) && messages.getLast().get("tool_calls") == null) {
            append(sb, "[Continue your previous answer from exactly where it stops. Write only the continuation, without repeating"
                    + " anything of it.]");
        }
        return sb.toString();
    }

    /** The images of a message content as Anthropic content blocks: the {@code image_url} parts with a base64 data URL. */
    private static List<Map<String, Object>> images(Object content) {
        List<Map<String, Object>> images = new ArrayList<>();
        if (content instanceof List<?> parts) {
            for (Object p : parts) {
                if (p instanceof Map<?, ?> part) {
                    images.addAll(image(part));
                }
            }
        }
        return images;
    }

    private static List<Map<String, Object>> image(Map<?, ?> part) {
        if (!"image_url".equals(part.get("type")) || !(part.get("image_url") instanceof Map<?, ?> image)
                || !(image.get("url") instanceof String url) || !url.startsWith("data:")) {
            return List.of();
        }
        int comma = url.indexOf(',');
        String header = comma < 0 ? "" : url.substring(5, comma);
        if (!header.endsWith(";base64")) {
            return List.of();
        }
        return List.of(obj("type", "image", "source", obj("type", "base64",
                "media_type", header.substring(0, header.length() - ";base64".length()), "data", url.substring(comma + 1))));
    }

    /** The text of a message content: a string, or the text parts of an array (images are marked, sent apart). */
    private static String text(Object content) {
        if (content instanceof String s) {
            return s;
        }
        StringBuilder sb = new StringBuilder();
        if (content instanceof List<?> parts) {
            for (Object p : parts) {
                if (p instanceof Map<?, ?> part) {
                    if (part.get("text") instanceof String t) {
                        sb.append(t);
                    } else if (!image(part).isEmpty()) {
                        sb.append("[an image, attached]");
                    } else {
                        sb.append("[").append(part.get("type")).append(" left out]");
                    }
                }
            }
        }
        return sb.toString();
    }

    private static void append(StringBuilder sb, String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        if (!sb.isEmpty()) {
            sb.append("\n\n");
        }
        sb.append(text);
    }

    /** The calls of the {@code <tool_calls>} block of an answer (none when there is no block or it is not a JSON array). */
    private static List<Object> toolCalls(String text, List<String> names) {
        List<Object> calls = new ArrayList<>();
        int open = text == null ? -1 : text.indexOf(CALLS_OPEN);
        int close = open < 0 ? -1 : text.indexOf(CALLS_CLOSE, open);
        Object value = null;
        if (open >= 0) {
            String block = text.substring(open + CALLS_OPEN.length(), close < 0 ? text.length() : close).strip();
            try {
                value = Json.parse(block);
            } catch (RuntimeException e) {
                // a model writing nested arguments by hand sometimes drops or swaps a closing bracket
                try {
                    value = Json.parse(balanced(block));
                    log("a <tool_calls> block with unbalanced brackets, repaired");
                } catch (RuntimeException again) {
                    log("a <tool_calls> block that is not JSON, answered as text: " + e.getMessage());
                }
            }
        }
        if (value instanceof Map<?, ?> single) {
            value = List.of(single);
        }
        if (value instanceof List<?> list) {
            for (Object c : list) {
                if (c instanceof Map<?, ?> call && call.get("name") instanceof String name && names.contains(name)) {
                    Object arguments = call.get("arguments") == null ? Map.of() : call.get("arguments");
                    String json = arguments instanceof String s ? s : Json.write(arguments);
                    calls.add(obj("id", "call_" + UUID.randomUUID().toString().replace("-", "").substring(0, 24), "type", "function",
                            "function", obj("name", name, "arguments", json)));
                }
            }
        }
        return calls;
    }

    /** The JSON with its brackets balanced: a closing bracket of the wrong kind gets the missing ones first, the end the rest. */
    static String balanced(String json) {
        StringBuilder out = new StringBuilder();
        java.util.ArrayDeque<Character> open = new java.util.ArrayDeque<>();
        boolean inString = false;
        boolean escaped = false;
        for (char c : json.toCharArray()) {
            if (inString) {
                out.append(c);
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            switch (c) {
                case '"' -> inString = true;
                case '{' -> open.push('}');
                case '[' -> open.push(']');
                case '}', ']' -> {
                    if (!open.contains(c)) {
                        // a closer with nothing to close: dropped
                        continue;
                    }
                    while (open.peek() != c) {
                        out.append(open.pop());
                    }
                    open.pop();
                }
                default -> {
                }
            }
            out.append(c);
        }
        while (!open.isEmpty()) {
            out.append(open.pop());
        }
        return out.toString();
    }

    private static String finishReason(String stopReason) {
        return "max_tokens".equals(stopReason) ? "length" : "stop";
    }

    // ------------------------------------------------------------------ responses

    private static Map<String, Object> chunk(String id, String model, Map<String, Object> delta, String finishReason) {
        Map<String, Object> choice = obj("index", 0L, "delta", delta, "finish_reason", finishReason);
        return obj("id", id, "object", "chat.completion.chunk", "created", now(), "model", model, "choices", List.of(choice));
    }

    private static Map<String, Object> usage(long prompt, long completion, long cached) {
        return obj("prompt_tokens", prompt, "completion_tokens", completion, "total_tokens", prompt + completion,
                "prompt_tokens_details", obj("cached_tokens", cached));
    }

    private static void startStream(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.sendResponseHeaders(200, 0);
    }

    private static void endStream(OutputStream out, String id, String model, String finish, Map<String, Object> usage) throws IOException {
        event(out, chunk(id, model, new LinkedHashMap<>(), finish));
        if (usage != null) {
            Map<String, Object> usageChunk = chunk(id, model, new LinkedHashMap<>(), null);
            usageChunk.put("choices", List.of());
            usageChunk.put("usage", usage);
            event(out, usageChunk);
        }
        out.write("data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static void event(OutputStream out, Object body) throws IOException {
        out.write(("data: " + Json.write(body) + "\n\n").getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static void sendJson(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = Json.write(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private static void sendError(HttpExchange exchange, int status, String message) throws IOException {
        sendJson(exchange, status, error(status, message));
    }

    private static Map<String, Object> error(int status, String message) {
        return obj("error", obj("message", message, "type", status == 502 ? "upstream_error" : "invalid_request_error"));
    }

    // ------------------------------------------------------------------ small things

    private static long now() {
        return System.currentTimeMillis() / 1000;
    }

    private static String seconds(long start) {
        return String.format(java.util.Locale.ROOT, "%.1fs", (System.currentTimeMillis() - start) / 1000.0);
    }

    private static String dollars(double cost) {
        return String.format(java.util.Locale.ROOT, "$%.4f", cost);
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static Map<String, Object> obj(Object... keysAndValues) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            m.put((String) keysAndValues[i], keysAndValues[i + 1]);
        }
        return m;
    }

    private static void log(String message) {
        System.err.println("[claude-proxy " + java.time.LocalTime.now().withNano(0) + "] " + message);
    }

    /** A minimal JSON reader and writer: objects are maps, arrays lists, numbers Long or Double. */
    static final class Json {
        private final String s;
        private int i;

        private Json(String s) {
            this.s = s;
        }

        static Object parse(String text) {
            Json json = new Json(text);
            Object value = json.value();
            json.ws();
            if (json.i != text.length()) {
                throw new IllegalArgumentException("trailing characters at " + json.i);
            }
            return value;
        }

        private void ws() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
                i++;
            }
        }

        private Object value() {
            ws();
            if (i >= s.length()) {
                throw new IllegalArgumentException("unexpected end");
            }
            char c = s.charAt(i);
            switch (c) {
                case '{' -> {
                    i++;
                    Map<String, Object> m = new LinkedHashMap<>();
                    ws();
                    if (s.charAt(i) == '}') {
                        i++;
                        return m;
                    }
                    while (true) {
                        ws();
                        String key = string();
                        ws();
                        expect(':');
                        m.put(key, value());
                        ws();
                        if (s.charAt(i) == ',') {
                            i++;
                        } else {
                            expect('}');
                            return m;
                        }
                    }
                }
                case '[' -> {
                    i++;
                    List<Object> l = new ArrayList<>();
                    ws();
                    if (s.charAt(i) == ']') {
                        i++;
                        return l;
                    }
                    while (true) {
                        l.add(value());
                        ws();
                        if (s.charAt(i) == ',') {
                            i++;
                        } else {
                            expect(']');
                            return l;
                        }
                    }
                }
                case '"' -> {
                    return string();
                }
                default -> {
                    if (s.startsWith("true", i)) {
                        i += 4;
                        return Boolean.TRUE;
                    }
                    if (s.startsWith("false", i)) {
                        i += 5;
                        return Boolean.FALSE;
                    }
                    if (s.startsWith("null", i)) {
                        i += 4;
                        return null;
                    }
                    int start = i;
                    while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) {
                        i++;
                    }
                    String n = s.substring(start, i);
                    if (n.isEmpty()) {
                        throw new IllegalArgumentException("unexpected '" + c + "' at " + start);
                    }
                    return n.contains(".") || n.contains("e") || n.contains("E") ? (Object) Double.parseDouble(n) : (Object) Long.parseLong(n);
                }
            }
        }

        private void expect(char c) {
            if (i >= s.length() || s.charAt(i) != c) {
                throw new IllegalArgumentException("expected '" + c + "' at " + i);
            }
            i++;
        }

        private String string() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n' -> sb.append('\n');
                    case 't' -> sb.append('\t');
                    case 'r' -> sb.append('\r');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'u' -> {
                        sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        i += 4;
                    }
                    default -> sb.append(e);
                }
            }
        }

        static String write(Object value) {
            StringBuilder sb = new StringBuilder();
            write(sb, value);
            return sb.toString();
        }

        private static void write(StringBuilder sb, Object value) {
            switch (value) {
                case null -> sb.append("null");
                case String str -> quote(sb, str);
                case Boolean b -> sb.append(b);
                case Double d when d == Math.rint(d) && !d.isInfinite() && Math.abs(d) < 1e15 -> sb.append(d.longValue());
                case Number n -> sb.append(n);
                case Map<?, ?> m -> {
                    sb.append('{');
                    boolean first = true;
                    for (Map.Entry<?, ?> e : m.entrySet()) {
                        if (!first) {
                            sb.append(',');
                        }
                        first = false;
                        quote(sb, String.valueOf(e.getKey()));
                        sb.append(':');
                        write(sb, e.getValue());
                    }
                    sb.append('}');
                }
                case List<?> l -> {
                    sb.append('[');
                    for (int k = 0; k < l.size(); k++) {
                        if (k > 0) {
                            sb.append(',');
                        }
                        write(sb, l.get(k));
                    }
                    sb.append(']');
                }
                default -> quote(sb, value.toString());
            }
        }

        private static void quote(StringBuilder sb, String str) {
            sb.append('"');
            for (int k = 0; k < str.length(); k++) {
                char c = str.charAt(k);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> {
                        if (c < 0x20) {
                            sb.append(String.format("\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                    }
                }
            }
            sb.append('"');
        }
    }
}
