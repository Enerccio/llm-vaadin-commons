package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService.Principal;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The MCP endpoint ({@code POST} {@value ApiDispatcher#PREFIX}{@code /mcp}): the Model Context Protocol's Streamable HTTP transport
 * without sessions or streams. Each call is one JSON-RPC 2.0 message (or a batch) answered with JSON: {@code initialize},
 * {@code ping}, {@code tools/list} and {@code tools/call}; a notification is answered 202 without a body. The key of the call is the
 * key of the API ({@code Authorization: Bearer}), so a client logs in as any client of the API does (an MCP client: the authorization
 * code grant, see {@code OAuthEndpoint}); the tools ({@link McpTool}) are the ones the key's scopes allow, run as its user.
 */
public class McpServer {

    private static final Logger log = LoggerFactory.getLogger(McpServer.class);

    /** The versions of the protocol the server speaks, the newest first. */
    public static final List<String> PROTOCOL_VERSIONS = List.of("2025-11-25", "2025-06-18", "2025-03-26");

    static final int PARSE_ERROR = -32700;
    static final int INVALID_REQUEST = -32600;
    static final int METHOD_NOT_FOUND = -32601;
    static final int INVALID_PARAMS = -32602;
    static final int INTERNAL_ERROR = -32603;

    /** The tools and the instructions of a call, as the application and its extensions give them. */
    public interface Tools {
        List<McpTool> tools() throws Exception;

        String instructions() throws Exception;
    }

    private final Tools tools;

    public McpServer(Tools tools) {
        this.tools = tools;
    }

    /** Answers the body of a {@code POST}, in the request context of the principal's user. */
    public ApiResponse handle(byte[] body, Principal principal) {
        JsonElement message;
        try {
            message = JsonParser.parseString(new String(body == null ? new byte[0] : body, StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            return ApiResponse.json(200, error(JsonNull.INSTANCE, PARSE_ERROR, "Parse error"));
        }
        if (message.isJsonArray()) {
            JsonArray answers = new JsonArray();
            for (JsonElement item : message.getAsJsonArray()) {
                JsonObject answer = answer(item, principal);
                if (answer != null) {
                    answers.add(answer);
                }
            }
            return answers.isEmpty() ? accepted() : ApiResponse.json(200, answers);
        }
        JsonObject answer = answer(message, principal);
        return answer == null ? accepted() : ApiResponse.json(200, answer);
    }

    private static ApiResponse accepted() {
        return new ApiResponse(202, "application/json; charset=utf-8", new byte[0], null);
    }

    /** The answer to one message, null for a notification or a response of the client. */
    private JsonObject answer(JsonElement element, Principal principal) {
        if (!element.isJsonObject()) {
            return error(JsonNull.INSTANCE, INVALID_REQUEST, "Invalid request");
        }
        JsonObject message = element.getAsJsonObject();
        JsonElement id = message.get("id");
        if (!message.has("method")) {
            // a response of the client (the server asks nothing): nothing to answer
            return id == null ? null : message.has("result") || message.has("error") ? null
                    : error(id, INVALID_REQUEST, "Invalid request");
        }
        if (!message.get("method").isJsonPrimitive()) {
            return error(id == null ? JsonNull.INSTANCE : id, INVALID_REQUEST, "Invalid request");
        }
        String method = message.get("method").getAsString();
        if (id == null || id.isJsonNull()) {
            return null;
        }
        JsonObject params = message.has("params") && message.get("params").isJsonObject() ? message.getAsJsonObject("params")
                : new JsonObject();
        try {
            return switch (method) {
                case "initialize" -> result(id, initialize(params));
                case "ping" -> result(id, new JsonObject());
                case "tools/list" -> result(id, list(principal));
                case "tools/call" -> call(id, params, principal);
                default -> error(id, METHOD_NOT_FOUND, "Method not found: " + method);
            };
        } catch (Exception e) {
            log.error("MCP: {} failed", method, e);
            return error(id, INTERNAL_ERROR, "Internal error");
        }
    }

    private JsonObject initialize(JsonObject params) throws Exception {
        String asked = params.has("protocolVersion") && params.get("protocolVersion").isJsonPrimitive()
                ? params.get("protocolVersion").getAsString() : null;
        JsonObject result = new JsonObject();
        result.addProperty("protocolVersion", PROTOCOL_VERSIONS.contains(asked) ? asked : PROTOCOL_VERSIONS.getFirst());
        JsonObject capabilities = new JsonObject();
        JsonObject toolCapabilities = new JsonObject();
        toolCapabilities.addProperty("listChanged", false);
        capabilities.add("tools", toolCapabilities);
        result.add("capabilities", capabilities);
        BuildInfo info = BuildInfo.current();
        JsonObject server = new JsonObject();
        server.addProperty("name", info.getId());
        server.addProperty("title", info.getName());
        server.addProperty("version", info.getVersion());
        result.add("serverInfo", server);
        String instructions = tools.instructions();
        if (StringUtils.isNotBlank(instructions)) {
            result.addProperty("instructions", instructions);
        }
        return result;
    }

    private JsonObject list(Principal principal) throws Exception {
        JsonArray list = new JsonArray();
        for (McpTool tool : allowed(principal).values()) {
            JsonObject json = new JsonObject();
            json.addProperty("name", tool.name());
            json.addProperty("description", tool.description());
            json.add("inputSchema", tool.inputSchema());
            JsonObject annotations = new JsonObject();
            annotations.addProperty("readOnlyHint", tool.readOnly());
            annotations.addProperty("openWorldHint", false);
            json.add("annotations", annotations);
            list.add(json);
        }
        JsonObject result = new JsonObject();
        result.add("tools", list);
        return result;
    }

    private JsonObject call(JsonElement id, JsonObject params, Principal principal) throws Exception {
        String name = params.has("name") && params.get("name").isJsonPrimitive() ? params.get("name").getAsString() : null;
        if (name == null) {
            return error(id, INVALID_PARAMS, "name is missing");
        }
        McpTool tool = allowed(principal).get(name);
        if (tool == null) {
            return error(id, INVALID_PARAMS, "Unknown tool: " + name);
        }
        JsonElement arguments = params.get("arguments");
        if (arguments != null && !arguments.isJsonNull() && !arguments.isJsonObject()) {
            return error(id, INVALID_PARAMS, "arguments is an object");
        }
        McpTool.Result result;
        try {
            result = tool.call(arguments == null || arguments.isJsonNull() ? new JsonObject() : arguments.getAsJsonObject(), principal);
        } catch (ApiException | IllegalArgumentException | IllegalStateException | SecurityException e) {
            result = McpTool.Result.error(StringUtils.defaultIfBlank(e.getMessage(), e.getClass().getSimpleName()));
        } catch (Exception e) {
            log.error("MCP: the tool {} failed", name, e);
            result = McpTool.Result.error("Internal error");
        }
        JsonObject answer = new JsonObject();
        JsonArray content = new JsonArray();
        JsonObject text = new JsonObject();
        text.addProperty("type", "text");
        text.addProperty("text", StringUtils.defaultString(result.text()));
        content.add(text);
        answer.add("content", content);
        answer.addProperty("isError", result.error());
        return result(id, answer);
    }

    /** The tools the key may use, by name; the first of a name wins. */
    private Map<String, McpTool> allowed(Principal principal) throws Exception {
        Map<String, McpTool> allowed = new LinkedHashMap<>();
        for (McpTool tool : new ArrayList<>(tools.tools())) {
            if (principal.has(tool.scope())) {
                allowed.putIfAbsent(tool.name(), tool);
            }
        }
        return allowed;
    }

    private static JsonObject result(JsonElement id, JsonObject result) {
        JsonObject answer = new JsonObject();
        answer.addProperty("jsonrpc", "2.0");
        answer.add("id", id);
        answer.add("result", result);
        return answer;
    }

    private static JsonObject error(JsonElement id, int code, String message) {
        JsonObject error = new JsonObject();
        error.addProperty("code", code);
        error.addProperty("message", message);
        JsonObject answer = new JsonObject();
        answer.addProperty("jsonrpc", "2.0");
        answer.add("id", id);
        answer.add("error", error);
        return answer;
    }
}
