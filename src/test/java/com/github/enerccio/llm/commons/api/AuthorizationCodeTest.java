package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.model.ApiKeyKind;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.AuthorizationCodeService;
import com.github.enerccio.llm.commons.domain.security.service.DeviceAuthorizationService;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.protocol.auth.AuthProtocol;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The login of an MCP client: discovery, the registration of the client, the authorization request, the user allowing it, and the
 * exchange of the code with PKCE.
 */
class AuthorizationCodeTest extends PlatformTestBase {

    private static final String BASE = "http://app.test:8080";
    private static final String VERIFIER = "a-verifier-of-at-least-forty-three-characters-0123456789";

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private ApiAccessService apiAccessService;

    @Autowired
    private DeviceAuthorizationService deviceAuthorizationService;

    @Autowired
    private AuthorizationCodeService authorizationCodeService;

    @Autowired
    private UserService userService;

    private OAuthEndpoint endpoint;
    private User user;

    @BeforeEach
    void setUp() throws Exception {
        endpoint = new OAuthEndpoint(apiKeyService, apiAccessService, deviceAuthorizationService, userService)
                .withAuthorizationCodes(authorizationCodeService);
        loginAdmin();
        apiAccessService.save(new ApiAccess(true, true, false, 60, 90));
        user = createUser();
        setPermission(user, PermissionType.API, true);
        loginAs(user);
    }

    @AfterEach
    void tearDown() throws Exception {
        loginAdmin();
        apiAccessService.save(ApiAccess.DEFAULT);
    }

    private ApiResponse get(String path, Map<String, String> query) {
        return endpoint.handle("GET", path, query, new byte[0], BASE, false, null);
    }

    private ApiResponse post(String path, String body) {
        return endpoint.handle("POST", path, Map.of(), body.getBytes(StandardCharsets.UTF_8), BASE, false, null);
    }

    private static JsonObject json(ApiResponse response) {
        return JsonParser.parseString(response.bodyText()).getAsJsonObject();
    }

    private static String challenge(String verifier) throws Exception {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
    }

    private static Map<String, String> queryOf(String location) {
        Map<String, String> query = new HashMap<>();
        String raw = URI.create(location).getRawQuery();
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            query.put(pair.substring(0, eq), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return query;
    }

    private String register(String redirectUri) {
        ApiResponse registered = post(AuthProtocol.REGISTER, "{\"client_name\":\"Agent\",\"redirect_uris\":[\"" + redirectUri + "\"],"
                + "\"token_endpoint_auth_method\":\"none\"}");
        assertThat(registered.status()).isEqualTo(201);
        JsonObject json = json(registered);
        assertThat(json.get("token_endpoint_auth_method").getAsString()).isEqualTo("none");
        return json.get("client_id").getAsString();
    }

    private Map<String, String> authorization(String clientId, String redirectUri) throws Exception {
        Map<String, String> query = new HashMap<>();
        query.put("response_type", "code");
        query.put("client_id", clientId);
        query.put("redirect_uri", redirectUri);
        query.put("state", "xyz");
        query.put("code_challenge", challenge(VERIFIER));
        query.put("code_challenge_method", "S256");
        return query;
    }

    @Test
    void anMcpClientFindsTheServerRegistersAndGetsTokensOnceTheUserAllowsIt() throws Exception {
        JsonObject resource = json(get(AuthProtocol.PROTECTED_RESOURCE_METADATA + "/api/v1/mcp", Map.of()));
        assertThat(resource.get("resource").getAsString()).isEqualTo(BASE + ApiDispatcher.PREFIX);
        assertThat(resource.getAsJsonArray("authorization_servers").get(0).getAsString()).isEqualTo(BASE);
        JsonObject metadata = json(get(AuthProtocol.OAUTH_METADATA, Map.of()));
        assertThat(metadata.get("authorization_endpoint").getAsString()).isEqualTo(BASE + AuthProtocol.AUTHORIZE);
        assertThat(metadata.get("registration_endpoint").getAsString()).isEqualTo(BASE + AuthProtocol.REGISTER);
        assertThat(metadata.getAsJsonArray("code_challenge_methods_supported").get(0).getAsString()).isEqualTo("S256");
        assertThat(endpoint.challenge(BASE)).contains("resource_metadata=\"" + BASE + AuthProtocol.PROTECTED_RESOURCE_METADATA + "\"");

        String redirect = "https://agent.example/callback";
        String clientId = register(redirect);
        ApiResponse authorize = get(AuthProtocol.AUTHORIZE, authorization(clientId, redirect));
        assertThat(authorize.status()).isEqualTo(302);
        String page = authorize.headers().get("Location");
        assertThat(page).startsWith(BASE + "/?" + AuthProtocol.AUTHORIZATION_PARAMETER + "=");
        String request = page.substring(page.indexOf('=') + 1);
        AuthorizationCodeService.Request waiting = authorizationCodeService.find(request);
        assertThat(waiting.clientName()).isEqualTo("Agent");
        assertThat(waiting.returnsTo()).isEqualTo("agent.example");

        String back = authorizationCodeService.approve(request);
        assertThat(back).startsWith(redirect + "?code=");
        Map<String, String> answer = queryOf(back);
        assertThat(answer.get("state")).isEqualTo("xyz");
        assertThat(answer.get("iss")).isEqualTo(BASE);
        assertThat(authorizationCodeService.find(request)).isNull();

        String exchange = "grant_type=authorization_code&code=" + answer.get("code") + "&client_id=" + URLEncoder.encode(clientId,
                StandardCharsets.UTF_8) + "&redirect_uri=" + URLEncoder.encode(redirect, StandardCharsets.UTF_8) + "&code_verifier=";
        ApiResponse wrong = post(AuthProtocol.TOKEN, exchange + "x" + VERIFIER);
        assertThat(wrong.status()).isEqualTo(400);
        assertThat(json(wrong).get("error").getAsString()).isEqualTo("invalid_grant");
        // a code is used once, also by a wrong verifier: the client starts again
        assertThat(post(AuthProtocol.TOKEN, exchange + VERIFIER).status()).isEqualTo(400);

        Map<String, String> again = queryOf(authorizationCodeService.approve(requestOf(clientId, redirect)));
        ApiResponse tokens = post(AuthProtocol.TOKEN, exchange.replace(answer.get("code"), again.get("code")) + VERIFIER);
        assertThat(tokens.status()).isEqualTo(200);
        String access = json(tokens).get("access_token").getAsString();
        assertThat(access).startsWith(ApiKeyService.tokenStart(ApiKeyKind.OAUTH));
        assertThat(json(tokens).get("refresh_token").getAsString()).startsWith(ApiKeyService.tokenStart(ApiKeyKind.REFRESH));
        ApiKeyService.Principal principal = apiKeyService.authenticateHeader("Bearer " + access);
        assertThat(principal.user().getLogin()).isEqualTo(user.getLogin());
        assertThat(apiKeyService.findClientsForUser()).anyMatch(k -> "Agent".equals(k.getName()));
    }

    private String requestOf(String clientId, String redirect) throws Exception {
        String page = get(AuthProtocol.AUTHORIZE, authorization(clientId, redirect)).headers().get("Location");
        return page.substring(page.indexOf('=') + 1);
    }

    @Test
    void anUnknownClientOrRedirectIsShownAPageAndNeverRedirected() throws Exception {
        String clientId = register("https://agent.example/callback");
        ApiResponse otherRedirect = get(AuthProtocol.AUTHORIZE, authorization(clientId, "https://evil.example/callback"));
        assertThat(otherRedirect.status()).isEqualTo(400);
        assertThat(otherRedirect.headers()).doesNotContainKey("Location");
        assertThat(otherRedirect.contentType()).startsWith("text/html");
        ApiResponse unknown = get(AuthProtocol.AUTHORIZE, authorization("c1.bm90LWEtY2xpZW50", "https://agent.example/callback"));
        assertThat(unknown.status()).isEqualTo(400);
        // a changed id is not the client: its redirect URIs are part of it
        String forged = "c1." + Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"n\":\"Agent\",\"r\":[\"javascript:alert(1)\"]}".getBytes(StandardCharsets.UTF_8));
        assertThat(get(AuthProtocol.AUTHORIZE, authorization(forged, "javascript:alert(1)")).status()).isEqualTo(400);
    }

    @Test
    void withoutPkceOrWithAnotherResponseTypeAPageIsShownAndTheBrowserIsNotSentToTheClient() throws Exception {
        String clientId = register("https://agent.example/callback");
        Map<String, String> query = authorization(clientId, "https://agent.example/callback");
        query.put("code_challenge_method", "plain");
        ApiResponse answer = get(AuthProtocol.AUTHORIZE, query);
        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.headers()).doesNotContainKey("Location");
        assertThat(answer.contentType()).startsWith("text/html");
        assertThat(answer.bodyText()).contains("PKCE");

        query = authorization(clientId, "https://agent.example/callback");
        query.put("response_type", "token");
        answer = get(AuthProtocol.AUTHORIZE, query);
        assertThat(answer.status()).isEqualTo(400);
        assertThat(answer.headers()).doesNotContainKey("Location");
        assertThat(answer.contentType()).startsWith("text/html");
    }

    @Test
    void requestsNobodyAnswersDoNotKeepANewLoginOut() throws Exception {
        String redirect = "https://agent.example/callback";
        String clientId = register(redirect);
        String first = requestOf(clientId, redirect);
        String last = first;
        for (int i = 0; i < 200; i++) {
            ApiResponse answer = get(AuthProtocol.AUTHORIZE, authorization(clientId, redirect));
            assertThat(answer.status()).isEqualTo(302);
            String page = answer.headers().get("Location");
            last = page.substring(page.indexOf('=') + 1);
        }
        assertThat(authorizationCodeService.find(first)).as("the one that waited longest went").isNull();
        assertThat(authorizationCodeService.find(last)).isNotNull();
        assertThat(authorizationCodeService.approve(last)).startsWith(redirect + "?code=");
    }

    @Test
    void aLoopbackRedirectMayUseAnyPortAndAPlainHttpHostIsRefused() throws Exception {
        String clientId = register("http://127.0.0.1:33418/callback");
        assertThat(get(AuthProtocol.AUTHORIZE, authorization(clientId, "http://127.0.0.1:50123/callback")).status()).isEqualTo(302);
        assertThat(get(AuthProtocol.AUTHORIZE, authorization(clientId, "http://127.0.0.1:50123/other")).status()).isEqualTo(400);
        ApiResponse refused = post(AuthProtocol.REGISTER, "{\"client_name\":\"x\",\"redirect_uris\":[\"http://agent.example/cb\"]}");
        assertThat(refused.status()).isEqualTo(400);
        assertThat(post(AuthProtocol.REGISTER, "{\"redirect_uris\":[\"javascript:alert(1)\"]}").status()).isEqualTo(400);
        // an app's own scheme
        assertThat(post(AuthProtocol.REGISTER, "{\"redirect_uris\":[\"agentapp://oauth/callback\"]}").status()).isEqualTo(201);
    }

    @Test
    void aRedirectUriWithAUserBeforeItsHostIsRefused() throws Exception {
        ApiResponse refused = post(AuthProtocol.REGISTER,
                "{\"client_name\":\"x\",\"redirect_uris\":[\"https://trusted.example@evil.example/cb\"]}");
        assertThat(refused.status()).isEqualTo(400);
        assertThat(json(refused).get("error").getAsString()).isEqualTo("invalid_redirect_uri");
        assertThat(post(AuthProtocol.REGISTER, "{\"redirect_uris\":[\"https://a:b@evil.example/cb\"]}").status()).isEqualTo(400);
        // an id made by hand with such a URI is no client
        String forged = "c1." + Base64.getUrlEncoder().withoutPadding().encodeToString(
                "{\"n\":\"Agent\",\"r\":[\"https://trusted.example@evil.example/cb\"]}".getBytes(StandardCharsets.UTF_8));
        assertThat(authorizationCodeService.client(forged)).isNull();
        // nor does a request add one to a loopback address
        String clientId = register("http://127.0.0.1:33418/callback");
        assertThat(get(AuthProtocol.AUTHORIZE, authorization(clientId, "http://user@127.0.0.1:50123/callback")).status()).isEqualTo(400);
        // the page names the host the browser goes to
        assertThat(new AuthorizationCodeService.Request("r", "Agent", "https://agent.example:8443/cb?x=trusted.example").returnsTo())
                .isEqualTo("agent.example:8443");
    }

    @Test
    void aDeniedClientIsSentBackWithAccessDenied() throws Exception {
        String clientId = register("https://agent.example/callback");
        String back = authorizationCodeService.deny(requestOf(clientId, "https://agent.example/callback"));
        assertThat(queryOf(back).get("error")).isEqualTo("access_denied");
        assertThat(queryOf(back).get("state")).isEqualTo("xyz");
    }

    @Test
    void withoutTheServiceNothingOfTheGrantIsOffered() {
        OAuthEndpoint plain = new OAuthEndpoint(apiKeyService, apiAccessService, deviceAuthorizationService, userService);
        JsonObject metadata = json(plain.handle("GET", AuthProtocol.OAUTH_METADATA, new byte[0], BASE, false));
        assertThat(metadata.get("authorization_endpoint").isJsonNull()).isTrue();
        assertThat(plain.handle("GET", AuthProtocol.AUTHORIZE, Map.of(), new byte[0], BASE, false, null).status()).isEqualTo(405);
    }
}
