package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The MCP endpoint: the JSON-RPC methods, the tools a key's scopes allow, a tool that calls a route of the API, and the errors.
 */
class McpServerTest extends PlatformTestBase {

    @Autowired
    private ApiDispatcher dispatcher;

    @Autowired
    private ApiKeyService apiKeyService;

    /** POST /notes/{note}/tags: answers with what it got, 400 for the tag "bad". */
    private final ApiRoute tags = new ApiRoute() {
        @Override
        public ApiDocs.Route route() {
            return new ApiDocs.Route("POST", "/notes/{note}/tags", ApiScope.WRITE, "Notes", "Tags a note", null, true,
                    ApiDocs.Body.COMMAND, ApiDocs.Answer.OBJECT);
        }

        @Override
        public ApiResponse handle(ApiCall call) {
            JsonObject body = JsonParser.parseString(new String(call.request().body(), StandardCharsets.UTF_8)).getAsJsonObject();
            if ("bad".equals(body.get("tag").getAsString())) {
                return ApiResponse.error(400, "No such tag");
            }
            JsonObject json = new JsonObject();
            json.addProperty("note", call.parameter("note"));
            json.addProperty("tag", body.get("tag").getAsString());
            json.addProperty("user", call.user().getLogin());
            return ApiResponse.json(200, json);
        }
    };

    private final List<McpTool> registered = new ArrayList<>();

    @BeforeEach
    void setUp() {
        JsonObject schema = JsonParser.parseString("{\"type\":\"object\",\"properties\":{\"note\":{\"type\":\"string\"},"
                + "\"tag\":{\"type\":\"string\"}},\"required\":[\"note\",\"tag\"]}").getAsJsonObject();
        registered.add(McpTool.route(tags, "tag_note", "Tags a note", schema));
        registered.add(new McpTool() {
            @Override
            public String name() {
                return "echo";
            }

            @Override
            public String description() {
                return "Says the text again";
            }

            @Override
            public JsonObject inputSchema() {
                return JsonParser.parseString("{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}}}").getAsJsonObject();
            }

            @Override
            public ApiScope scope() {
                return ApiScope.READ;
            }

            @Override
            public Result call(JsonObject arguments, ApiKeyService.Principal principal) {
                if (!arguments.has("text")) {
                    throw new IllegalArgumentException("text is missing");
                }
                return Result.ok(arguments.get("text").getAsString());
            }
        });
        registered.forEach(dispatcher::registerMcpTool);
    }

    @AfterEach
    void tearDown() {
        registered.forEach(dispatcher::unregisterMcpTool);
    }

    private String key(ApiScope... scopes) throws Exception {
        User user = createUser();
        setPermission(user, PermissionType.API, true);
        loginAs(user);
        String token = apiKeyService.create(uniqueName("key"), Set.of(scopes), null).token();
        loginAs(new User());
        return token;
    }

    private ApiResponse post(String token, String body) {
        return dispatcher.handle(new ApiRequest("POST", ApiDispatcher.PREFIX + "/mcp", Map.of(), token == null ? null : "Bearer " + token,
                body.getBytes(StandardCharsets.UTF_8)));
    }

    private JsonObject rpc(String token, String method, String params) {
        ApiResponse response = post(token, "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"" + method + "\",\"params\":" + params + "}");
        assertThat(response.status()).isEqualTo(200);
        JsonObject json = JsonParser.parseString(response.bodyText()).getAsJsonObject();
        assertThat(json.get("id").getAsInt()).isEqualTo(7);
        return json;
    }

    private static List<String> names(JsonObject list) {
        List<String> names = new ArrayList<>();
        for (JsonElement tool : list.getAsJsonObject("result").getAsJsonArray("tools")) {
            names.add(tool.getAsJsonObject().get("name").getAsString());
        }
        return names;
    }

    @Test
    void aClientInitializesListsAndCallsTheToolsItsKeyAllows() throws Exception {
        String write = key(ApiScope.WRITE);
        JsonObject init = rpc(write, "initialize", "{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                + "\"clientInfo\":{\"name\":\"test\",\"version\":\"1\"}}").getAsJsonObject("result");
        assertThat(init.get("protocolVersion").getAsString()).isEqualTo("2025-06-18");
        assertThat(init.getAsJsonObject("capabilities").has("tools")).isTrue();
        assertThat(rpc(write, "initialize", "{\"protocolVersion\":\"1999-01-01\"}").getAsJsonObject("result").get("protocolVersion")
                .getAsString()).isEqualTo(McpServer.PROTOCOL_VERSIONS.getFirst());
        assertThat(post(write, "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}").status()).isEqualTo(202);
        assertThat(rpc(write, "ping", "{}").has("result")).isTrue();

        assertThat(names(rpc(write, "tools/list", "{}"))).contains("tag_note", "echo");
        JsonObject tagged = rpc(write, "tools/call", "{\"name\":\"tag_note\",\"arguments\":{\"note\":\"n1\",\"tag\":\"red\"}}")
                .getAsJsonObject("result");
        assertThat(tagged.get("isError").getAsBoolean()).isFalse();
        JsonObject answer = JsonParser.parseString(tagged.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString())
                .getAsJsonObject();
        assertThat(answer.get("note").getAsString()).isEqualTo("n1");
        assertThat(answer.get("tag").getAsString()).isEqualTo("red");
        assertThat(answer.has("user")).isTrue();

        JsonObject refused = rpc(write, "tools/call", "{\"name\":\"tag_note\",\"arguments\":{\"note\":\"n1\",\"tag\":\"bad\"}}")
                .getAsJsonObject("result");
        assertThat(refused.get("isError").getAsBoolean()).isTrue();
        assertThat(refused.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString()).isEqualTo("No such tag");
        JsonObject missing = rpc(write, "tools/call", "{\"name\":\"echo\",\"arguments\":{}}").getAsJsonObject("result");
        assertThat(missing.get("isError").getAsBoolean()).isTrue();
    }

    @Test
    void anArgumentOfThePathIsOneSegment() throws Exception {
        String write = key(ApiScope.WRITE);
        for (String note : List.of("n1/../n2", "..", ".", "a/b", "/", " ")) {
            JsonObject refused = rpc(write, "tools/call", "{\"name\":\"tag_note\",\"arguments\":{\"note\":\"" + note
                    + "\",\"tag\":\"red\"}}").getAsJsonObject("result");
            assertThat(refused.get("isError").getAsBoolean()).as(note).isTrue();
            assertThat(refused.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString()).as(note).startsWith("note ");
        }
        JsonObject dotted = rpc(write, "tools/call", "{\"name\":\"tag_note\",\"arguments\":{\"note\":\"v1.2..x\",\"tag\":\"red\"}}")
                .getAsJsonObject("result");
        assertThat(dotted.get("isError").getAsBoolean()).isFalse();
    }

    @Test
    void aReadKeySeesAndCallsOnlyTheToolsThatRead() throws Exception {
        String read = key(ApiScope.READ);
        List<String> names = names(rpc(read, "tools/list", "{}"));
        assertThat(names).contains("echo").doesNotContain("tag_note");
        JsonObject denied = rpc(read, "tools/call", "{\"name\":\"tag_note\",\"arguments\":{\"note\":\"n1\",\"tag\":\"red\"}}");
        assertThat(denied.getAsJsonObject("error").get("code").getAsInt()).isEqualTo(-32602);
    }

    @Test
    void errorsOfTheProtocolAndOfTheTransport() throws Exception {
        String read = key(ApiScope.READ);
        assertThat(post(null, "{}").status()).isEqualTo(401);
        JsonObject parse = JsonParser.parseString(post(read, "{not json").bodyText()).getAsJsonObject();
        assertThat(parse.getAsJsonObject("error").get("code").getAsInt()).isEqualTo(-32700);
        assertThat(rpc(read, "resources/list", "{}").getAsJsonObject("error").get("code").getAsInt()).isEqualTo(-32601);
        JsonArray batch = JsonParser.parseString(post(read, "[{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"},"
                + "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}]").bodyText()).getAsJsonArray();
        assertThat(batch.size()).isEqualTo(1);
        ApiResponse get = dispatcher.handle(new ApiRequest("GET", ApiDispatcher.PREFIX + "/mcp", Map.of(), "Bearer " + read, null));
        assertThat(get.status()).isEqualTo(405);
        assertThat(get.headers().get("Allow")).isEqualTo("POST");
    }
}
