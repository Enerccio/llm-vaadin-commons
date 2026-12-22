package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService.Principal;
import com.github.enerccio.llm.commons.domain.service.function.FunctionDefinition;
import com.github.enerccio.llm.commons.domain.service.function.FunctionSet;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A tool of the MCP endpoint ({@value ApiDispatcher#PREFIX}{@code /mcp}, {@link McpServer}): what an agent connected to the
 * application may call. The application lists its tools with an {@link McpToolProvider} bean (or {@code McpTool} beans), an extension
 * registers them with {@link ApiDispatcher#registerMcpTool}. A tool is listed to a key that has its {@link #scope()} and runs in the
 * request context of the key's user, as a route of the API does.
 * <p>
 * Two kinds are ready made: {@link #route} calls a route of the API, so a tool and its route can't drift apart, and
 * {@link #functions} offers the functions an application gives its own language model ({@code @LLMFunction}).
 */
public interface McpTool {

    /** What a call answers: text for the model, and whether it is an error the model may correct. */
    record Result(String text, boolean error) {

        public static Result ok(String text) {
            return new Result(text, false);
        }

        public static Result error(String text) {
            return new Result(text, true);
        }
    }

    /** The name the agent calls the tool by: 1-64 letters, digits, '_' or '-'. */
    String name();

    /** What the tool does and when to use it. */
    String description();

    /** The JSON Schema ({@code type: object}) of the arguments. */
    JsonObject inputSchema();

    /** The scope the key needs to see and call the tool ({@link ApiScope#READ} or {@link ApiScope#WRITE}). */
    ApiScope scope();

    /** Whether the tool only reads (the hint {@code readOnlyHint}); by default when its scope is {@link ApiScope#READ}. */
    default boolean readOnly() {
        return scope() == ApiScope.READ;
    }

    /**
     * Runs the tool in the request context of the key's user. {@link IllegalArgumentException}, {@link IllegalStateException},
     * {@link SecurityException} and {@link ApiException} become an error result with their message; anything else an internal error.
     */
    Result call(JsonObject arguments, Principal principal) throws Exception;

    /**
     * A tool that calls a route of the API: the arguments named as the {@code {name}} segments of its path fill them (each is one
     * segment: a value that is empty, has a {@code /} or is {@code .} or {@code ..} is an error result), the others go
     * to the query of a {@code GET} or {@code DELETE} (as text) or to the JSON body of a {@code POST} or {@code PUT}. The result is the
     * route's answer; an answer of 400 and above is an error result with its message.
     *
     * @param inputSchema the arguments, the path's segments among them
     */
    static McpTool route(ApiRoute route, String name, String description, JsonObject inputSchema) {
        return new RouteTool(route, name, description, inputSchema);
    }

    /**
     * Tools of functions written for the application's model ({@code @LLMFunction} methods, their definitions from
     * {@code FunctionRegistry.definitionsOf}): their schemas as they are, called on the set the supplier binds for each call (in the
     * user's request context, so it may make an object of the request), synchronously.
     *
     * @param functions a function whose name the supplier's set does not have is left out
     */
    static List<McpTool> functions(List<FunctionDefinition> functions, Supplier<FunctionSet> bind, ApiScope scope, boolean readOnly) {
        List<McpTool> tools = new ArrayList<>();
        for (FunctionDefinition function : functions) {
            JsonObject schema = JsonParser.parseString(function.getParametersSchema().toString()).getAsJsonObject();
            tools.add(new McpTool() {
                @Override
                public String name() {
                    return function.getName();
                }

                @Override
                public String description() {
                    return function.getDescription();
                }

                @Override
                public JsonObject inputSchema() {
                    return schema.deepCopy();
                }

                @Override
                public ApiScope scope() {
                    return scope;
                }

                @Override
                public boolean readOnly() {
                    return readOnly;
                }

                @Override
                public Result call(JsonObject arguments, Principal principal) throws Exception {
                    FunctionSet set = bind.get();
                    try {
                        return Result.ok(set.call(function.getName(), arguments.toString(), Runnable::run, () -> false).get());
                    } catch (ExecutionException e) {
                        Throwable cause = e.getCause() == null ? e : e.getCause();
                        return Result.error(cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage());
                    }
                }
            });
        }
        return tools;
    }

    /** {@link #route}. */
    final class RouteTool implements McpTool {

        private static final Pattern PARAMETER = Pattern.compile("\\{([a-zA-Z]+)}");

        private final ApiRoute route;
        private final String name;
        private final String description;
        private final JsonObject inputSchema;

        RouteTool(ApiRoute route, String name, String description, JsonObject inputSchema) {
            this.route = route;
            this.name = name;
            this.description = description;
            this.inputSchema = inputSchema;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public String description() {
            return description;
        }

        @Override
        public JsonObject inputSchema() {
            return inputSchema.deepCopy();
        }

        @Override
        public ApiScope scope() {
            ApiScope scope = route.route().scope();
            return scope == null ? ApiScope.READ : scope;
        }

        @Override
        public boolean readOnly() {
            return "GET".equalsIgnoreCase(route.route().method());
        }

        @Override
        public Result call(JsonObject arguments, Principal principal) throws Exception {
            String method = route.route().method().toUpperCase(java.util.Locale.ROOT);
            JsonObject rest = arguments.deepCopy();
            Map<String, String> parameters = new LinkedHashMap<>();
            StringBuilder path = new StringBuilder();
            Matcher matcher = PARAMETER.matcher(route.route().path());
            int last = 0;
            while (matcher.find()) {
                String parameter = matcher.group(1);
                JsonElement value = rest.remove(parameter);
                if (value == null || value.isJsonNull() || text(value).isBlank()) {
                    return Result.error(parameter + " is missing");
                }
                if (!isSegment(text(value))) {
                    return Result.error(parameter + " is one segment of a path: no /, not . or ..");
                }
                parameters.put(parameter, text(value));
                path.append(route.route().path(), last, matcher.start()).append(text(value));
                last = matcher.end();
            }
            path.append(route.route().path().substring(last));
            Map<String, String> query = new LinkedHashMap<>();
            byte[] body = new byte[0];
            if (method.equals("GET") || method.equals("DELETE")) {
                for (Map.Entry<String, JsonElement> entry : rest.entrySet()) {
                    if (!entry.getValue().isJsonNull()) {
                        query.put(entry.getKey(), text(entry.getValue()));
                    }
                }
            } else {
                body = rest.toString().getBytes(StandardCharsets.UTF_8);
            }
            ApiRequest request = new ApiRequest(method, ApiDispatcher.PREFIX + path, query, null, body);
            ApiResponse response = route.handle(new ApiCall(request, parameters, principal));
            String text = response.bodyText();
            if (response.status() >= 400) {
                return Result.error(errorOf(text, response.status()));
            }
            return Result.ok(text.isBlank() ? "OK" : text);
        }

        /** Whether the value can be one segment of the route's path, as a call over HTTP would have it. */
        static boolean isSegment(String value) {
            return !value.isBlank() && value.indexOf('/') < 0 && !value.equals(".") && !value.equals("..");
        }

        private static String text(JsonElement value) {
            return value.isJsonPrimitive() ? value.getAsString() : value.toString();
        }

        private static String errorOf(String body, int status) {
            try {
                JsonElement json = JsonParser.parseString(body);
                if (json.isJsonObject() && json.getAsJsonObject().has("error")) {
                    return json.getAsJsonObject().get("error").getAsString();
                }
            } catch (RuntimeException e) {
                // not JSON: the text as it is
            }
            return body.isBlank() ? "Failed (" + status + ")" : body;
        }
    }
}
