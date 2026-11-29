package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The calls of the API without an application's targets, the calls an extension adds ({@link ApiRoute}), and that the description
 * lists exactly the fixed calls the dispatcher answers.
 */
class ApiRoutesTest extends PlatformTestBase {

    @Autowired
    private ApiDispatcher dispatcher;

    @Autowired
    private ApiKeyService apiKeyService;

    private final ApiRoute thing = new ApiRoute() {
        @Override
        public ApiDocs.Route route() {
            return new ApiDocs.Route("GET", "/things/{thing}", ApiScope.READ, "Things", "One thing", null, false, ApiDocs.Body.NONE,
                    ApiDocs.Answer.OBJECT);
        }

        @Override
        public Map<String, String> pathParameters() {
            return Map.of("thing", "The name of a thing");
        }

        @Override
        public ApiResponse handle(ApiCall call) {
            JsonObject json = new JsonObject();
            json.addProperty("thing", call.parameter("thing"));
            json.addProperty("user", call.user().getLogin());
            return ApiResponse.json(200, json);
        }
    };

    @AfterEach
    void tearDown() {
        dispatcher.unregisterRoute(thing);
    }

    private String key(ApiScope... scopes) throws Exception {
        User user = Set.of(scopes).stream().anyMatch(ApiScope::isAdministration) ? createUser(uniqueName("admin"), "password", true) : createUser();
        setPermission(user, PermissionType.API, true);
        loginAs(user);
        String token = apiKeyService.create(uniqueName("key"), Set.of(scopes), null).token();
        loginAs(new User());
        return token;
    }

    private ApiResponse get(String token, String path) {
        return dispatcher.handle(new ApiRequest("GET", ApiDispatcher.PREFIX + path, Map.of(), token == null ? null : "Bearer " + token, null));
    }

    private JsonObject paths(ApiResponse spec) {
        assertThat(spec.status()).isEqualTo(200);
        return JsonParser.parseString(spec.bodyText()).getAsJsonObject().getAsJsonObject("paths");
    }

    @Test
    void withoutTargetsThereAreNoTargetCalls() throws Exception {
        String token = key(ApiScope.READ);
        assertThat(get(token, "/books").status()).isEqualTo(404);
        JsonObject paths = paths(get(token, "/openapi.json"));
        assertThat(paths.keySet()).contains("/commands/{command}").noneMatch(p -> p.contains("{target}") || p.contains("book"));
        assertThat(dispatcher.routes()).extracting(ApiDocs.Route::path).containsExactlyElementsOf(
                ApiDocs.ROUTES.stream().map(ApiDocs.Route::path).toList());
    }

    @Test
    void anExtensionAddsACall() throws Exception {
        String read = key(ApiScope.READ);
        assertThat(get(read, "/things/hammer").status()).isEqualTo(404);

        dispatcher.registerRoute(thing);
        ApiResponse answer = get(read, "/things/hammer");
        assertThat(answer.status()).isEqualTo(200);
        assertThat(JsonParser.parseString(answer.bodyText()).getAsJsonObject().get("thing").getAsString()).isEqualTo("hammer");
        assertThat(get(read, "/things").status()).isEqualTo(404);
        assertThat(get(key(ApiScope.UPDATE), "/things/hammer").status()).as("the scope of the route").isEqualTo(403);
        assertThat(get(null, "/things/hammer").status()).isEqualTo(401);

        JsonObject op = paths(get(null, "/openapi.json")).getAsJsonObject("/things/{thing}").getAsJsonObject("get");
        assertThat(op.getAsJsonArray("parameters").get(0).getAsJsonObject().get("description").getAsString())
                .isEqualTo("The name of a thing");

        dispatcher.unregisterRoute(thing);
        assertThat(get(read, "/things/hammer").status()).isEqualTo(404);
    }

    @Test
    void aCallTheApiHasOrOneUnderAdminIsRefused() {
        assertThatThrownBy(() -> dispatcher.registerRoute(route("GET", "/commands")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dispatcher.registerRoute(route("GET", "/runs/{id}")))
                .as("another name of the parameter is the same call").isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> dispatcher.registerRoute(route("POST", "/admin/things")))
                .isInstanceOf(IllegalArgumentException.class);
        dispatcher.registerRoute(thing);
        assertThatThrownBy(() -> dispatcher.registerRoute(route("GET", "/things/{other}")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static ApiRoute route(String method, String path) {
        return new ApiRoute() {
            @Override
            public ApiDocs.Route route() {
                return new ApiDocs.Route(method, path, null, "Test", "Test", null, false, ApiDocs.Body.NONE, ApiDocs.Answer.OBJECT);
            }

            @Override
            public ApiResponse handle(ApiCall call) {
                return ApiResponse.json(200, new JsonObject());
            }
        };
    }

    @Test
    void theDescriptionListsExactlyTheFixedCallsOfTheDispatcher() throws Exception {
        String source = Files.readString(Path.of("src/main/java/com/github/enerccio/llm/commons/api/ApiDispatcher.java"));
        Matcher m = Pattern.compile("call\\.is\\(\"(\\w+)\"((?:,\\s*\"[^\"]*\")*)\\)").matcher(source);
        Set<String> answered = new TreeSet<>();
        while (m.find()) {
            String segments = Pattern.compile("\"([^\"]*)\"").matcher(m.group(2)).results().map(r -> r.group(1))
                    .collect(Collectors.joining("/"));
            answered.add(m.group(1) + " /" + segments);
        }
        Set<String> documented = ApiDocs.ROUTES.stream().map(r -> r.method() + " " + r.path().replaceAll("\\{\\w+}", "*"))
                .collect(Collectors.toCollection(TreeSet::new));
        assertThat(answered).as("the calls found in ApiDispatcher").hasSizeGreaterThan(10);
        assertThat(documented).isEqualTo(answered);
    }
}
