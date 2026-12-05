package com.github.enerccio.llm.commons.protocol.auth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.annotations.SerializedName;
import com.networknt.schema.InputFormat;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The schemas are the source of truth: every record has its schema with the same properties, and what the records serialize to
 * (with Gson, as the server does) is valid by the schemas. An application's protocol module that refers to these schemas maps
 * {@link #BASE} to {@code classpath:llm-commons-protocol/schemas/} the same way.
 */
class AuthSchemaContractTest {

    static final String BASE = "https://github.com/Enerccio/llm-vaadin-commons/protocol/v1/";

    static final List<Class<? extends Record>> RECORDS = List.of(AuthInfo.class, OAuthEndpoints.class, DeviceAuthorization.class,
            TokenResponse.class, LocalToken.class, OAuthError.class, OAuthMetadata.class, ProtectedResourceMetadata.class,
            ClientRegistration.class);

    static final List<Class<? extends Enum<?>>> ENUMS = List.of(AuthMethod.class);

    /** As the server writes them: nulls included. */
    static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private final JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012,
            builder -> builder.schemaMappers(m -> m.mapPrefix(BASE, "classpath:llm-commons-protocol/schemas/")));

    /** One of each record, as a server sends them. */
    static List<Record> samples() {
        return List.of(
                new AuthInfo(List.of(AuthMethod.OAUTH, AuthMethod.TOKEN),
                        new OAuthEndpoints("http://h/oauth/device_authorization", "http://h/oauth/token", "http://h/?device")),
                new AuthInfo(List.of(AuthMethod.NONE), null),
                new OAuthEndpoints("http://h/oauth/device_authorization", "http://h/oauth/token", "http://h/?device"),
                new DeviceAuthorization("dc", "BCDF-GHJK", "http://h/?device", "http://h/?device=BCDF-GHJK", 600, 5),
                new TokenResponse("appa_x", "Bearer", 3600, "appr_y"),
                new LocalToken("appl_x", "Bearer", 3600),
                new OAuthError("authorization_pending", null),
                new OAuthError("invalid_grant", "The refresh token is not valid"),
                new OAuthMetadata("http://h", "http://h/oauth/device_authorization", "http://h/oauth/token",
                        List.of(AuthProtocol.DEVICE_CODE_GRANT, AuthProtocol.REFRESH_TOKEN_GRANT), List.of("none")),
                new OAuthMetadata("http://h", "http://h/oauth/device_authorization", "http://h/oauth/token",
                        List.of(AuthProtocol.DEVICE_CODE_GRANT, AuthProtocol.AUTHORIZATION_CODE_GRANT, AuthProtocol.REFRESH_TOKEN_GRANT),
                        List.of("none"), "http://h/oauth/authorize", "http://h/oauth/register", List.of("code"), List.of("S256"),
                        List.of("READ", "WRITE")),
                new ProtectedResourceMetadata("http://h/api/v1", List.of("http://h"), List.of("READ", "WRITE"), List.of("header"), "App"),
                new ClientRegistration("c_x", 1767225600L, "Agent", List.of("http://127.0.0.1:33418/callback"),
                        List.of(AuthProtocol.AUTHORIZATION_CODE_GRANT, AuthProtocol.REFRESH_TOKEN_GRANT), List.of("code"), "none"));
    }

    @Test
    void everyRecordHasItsSchemaWithTheSameProperties() throws IOException {
        for (Class<? extends Record> type : RECORDS) {
            JsonObject schema = read(type.getSimpleName());
            assertThat(schema.get("title").getAsString()).isEqualTo(type.getSimpleName());
            assertThat(schema.get("$id").getAsString()).isEqualTo(BASE + type.getSimpleName() + ".schema.json");
            Set<String> properties = schema.getAsJsonObject("properties").keySet();
            assertThat(properties).as(type.getSimpleName()).containsExactlyInAnyOrderElementsOf(jsonNames(type));
            schema.getAsJsonArray("required").forEach(r -> assertThat(properties).as(type.getSimpleName()).contains(r.getAsString()));
        }
    }

    @Test
    void theEnumsAreTheirSchemas() throws IOException {
        for (Class<? extends Enum<?>> type : ENUMS) {
            JsonObject schema = read(type.getSimpleName());
            List<String> names = Arrays.stream(type.getEnumConstants()).map(m -> GSON.toJson(m).replace("\"", "")).toList();
            assertThat(values(schema.getAsJsonArray("enum"))).as(type.getSimpleName()).containsExactlyElementsOf(names);
        }
    }

    @Test
    void samplesAreValid() {
        for (Record sample : samples()) {
            assertThat(errors(sample.getClass(), GSON.toJson(sample))).as(sample.toString()).isEmpty();
        }
        assertThat(samples().stream().map(Object::getClass).distinct()).containsExactlyInAnyOrderElementsOf(RECORDS);
    }

    @Test
    void invalidMessagesAreCaught() {
        assertThat(errors(AuthInfo.class, "{\"methods\": [\"magic\"]}")).isNotEmpty();
        assertThat(errors(TokenResponse.class, "{\"access_token\": \"a\"}")).isNotEmpty();
        assertThat(errors(DeviceAuthorization.class, "{\"device_code\": \"d\"}")).isNotEmpty();
    }

    private Set<ValidationMessage> errors(Class<?> type, String json) {
        JsonSchema schema = factory.getSchema(SchemaLocation.of(BASE + type.getSimpleName() + ".schema.json"));
        return schema.validate(json, InputFormat.JSON);
    }

    private static List<String> jsonNames(Class<? extends Record> type) {
        List<String> names = new ArrayList<>();
        for (RecordComponent component : type.getRecordComponents()) {
            try {
                SerializedName name = type.getDeclaredField(component.getName()).getAnnotation(SerializedName.class);
                names.add(name != null ? name.value() : component.getName());
            } catch (NoSuchFieldException e) {
                throw new IllegalStateException(e);
            }
        }
        return names;
    }

    private static List<String> values(JsonArray array) {
        List<String> values = new ArrayList<>();
        array.forEach(v -> values.add(v.getAsString()));
        return values;
    }

    private JsonObject read(String name) throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/llm-commons-protocol/schemas/" + name + ".schema.json")) {
            assertThat(in).as(name).isNotNull();
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
