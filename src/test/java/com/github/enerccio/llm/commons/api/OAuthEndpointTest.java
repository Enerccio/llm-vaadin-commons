package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.model.ApiKey;
import com.github.enerccio.llm.commons.domain.security.model.ApiKeyKind;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.DeviceAuthorizationService;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;
import com.github.enerccio.llm.commons.protocol.auth.AuthProtocol;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The login of clients over HTTP: the device authorization grant with refresh tokens, the pairing offer, the token of a client on
 * the server's own machine, and what the administrator turns off.
 */
class OAuthEndpointTest extends PlatformTestBase {

    private static final String BASE = "http://app.test:8080";

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private ApiAccessService apiAccessService;

    @Autowired
    private DeviceAuthorizationService deviceAuthorizationService;

    @Autowired
    private ApiConfiguration configuration;

    @Autowired
    private UserService userService;

    private OAuthEndpoint endpoint;
    private User user;

    @BeforeEach
    void setUp() throws Exception {
        endpoint = new OAuthEndpoint(apiKeyService, apiAccessService, deviceAuthorizationService, userService);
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
        configuration.setNoAuth(false);
        configuration.setNoAuthUser(null);
        configuration.setPublicUrl(null);
    }

    private record Answer(int status, JsonObject json) {
        String get(String name) {
            return json.has(name) && !json.get(name).isJsonNull() ? json.get(name).getAsString() : null;
        }
    }

    private Answer call(String method, String path, String form, boolean local) {
        ApiResponse response = endpoint.handle(method, path, form == null ? new byte[0] : form.getBytes(StandardCharsets.UTF_8),
                BASE, local);
        return new Answer(response.status(), JsonParser.parseString(response.bodyText()).getAsJsonObject());
    }

    private Answer form(String path, String form) {
        return call("POST", path, form, false);
    }

    @Test
    void aDeviceGetsItsTokensOnceTheUserApproves() throws Exception {
        Answer metadata = call("GET", AuthProtocol.OAUTH_METADATA, null, false);
        assertThat(metadata.status()).isEqualTo(200);
        assertThat(metadata.get("token_endpoint")).isEqualTo(BASE + AuthProtocol.TOKEN);

        Answer codes = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=kitchen-pi&client_name=Kitchen%20Pi");
        assertThat(codes.status()).isEqualTo(200);
        String deviceCode = codes.get("device_code");
        String userCode = codes.get("user_code");
        assertThat(userCode).matches("[A-Z]{4}-[A-Z]{4}");
        assertThat(codes.get("verification_uri_complete")).isEqualTo(BASE + "/?device=" + userCode);

        Answer pending = form(AuthProtocol.TOKEN, "grant_type=" + AuthProtocol.DEVICE_CODE_GRANT + "&device_code=" + deviceCode);
        assertThat(pending.status()).isEqualTo(400);
        assertThat(pending.get("error")).isEqualTo("authorization_pending");
        Answer tooFast = form(AuthProtocol.TOKEN, "grant_type=" + AuthProtocol.DEVICE_CODE_GRANT + "&device_code=" + deviceCode);
        assertThat(tooFast.get("error")).isEqualTo("slow_down");

        // the user types the code in any case, without the dash
        assertThat(deviceAuthorizationService.find(userCode.replace("-", "").toLowerCase(Locale.ROOT)).clientName()).isEqualTo("Kitchen Pi");
        deviceAuthorizationService.approve(userCode);

        Answer tokens = form(AuthProtocol.TOKEN, "grant_type=" + AuthProtocol.DEVICE_CODE_GRANT + "&device_code=" + deviceCode);
        assertThat(tokens.status()).isEqualTo(200);
        String access = tokens.get("access_token");
        String refresh = tokens.get("refresh_token");
        assertThat(access).startsWith(ApiKeyService.tokenStart(ApiKeyKind.OAUTH));
        assertThat(refresh).startsWith(ApiKeyService.tokenStart(ApiKeyKind.REFRESH));
        // given once
        assertThat(form(AuthProtocol.TOKEN, "grant_type=" + AuthProtocol.DEVICE_CODE_GRANT + "&device_code=" + deviceCode).get("error"))
                .isEqualTo("invalid_grant");

        ApiKeyService.Principal principal = apiKeyService.authenticate(access);
        assertThat(principal.user().getId()).isEqualTo(user.getId());
        assertThat(principal.method()).isEqualTo(AuthMethod.OAUTH);
        assertThat(apiKeyService.authenticate(refresh)).as("a refresh token authenticates no call").isNull();
        assertThat(apiKeyService.findClientsForUser()).extracting(ApiKey::getName).containsExactly("Kitchen Pi");

        Answer renewed = form(AuthProtocol.TOKEN, "grant_type=refresh_token&refresh_token=" + refresh);
        assertThat(renewed.status()).isEqualTo(200);
        assertThat(apiKeyService.authenticate(renewed.get("access_token"))).isNotNull();
        assertThat(apiKeyService.authenticate(access)).isNull();
        // still one device in the list, with both rows kept
        assertThat(apiKeyService.findClientsForUser()).hasSize(1);
        assertThat(apiKeyService.findAllForUser()).filteredOn(k -> !k.isDeleted()).hasSize(2);
        assertThat(form(AuthProtocol.TOKEN, "grant_type=refresh_token&refresh_token=" + refresh + "x").get("error"))
                .as("a wrong text changes nothing").isEqualTo("invalid_grant");
        assertThat(apiKeyService.authenticate(renewed.get("access_token"))).isNotNull();

        // revoking the device stops both of its tokens
        assertThat(apiKeyService.revoke(apiKeyService.findClientsForUser().getFirst().getUuid())).isTrue();
        assertThat(apiKeyService.authenticate(renewed.get("access_token"))).isNull();
        assertThat(form(AuthProtocol.TOKEN, "grant_type=refresh_token&refresh_token=" + renewed.get("refresh_token")).get("error"))
                .isEqualTo("invalid_grant");
        assertThat(apiKeyService.findClientsForUser()).isEmpty();
    }

    @Test
    void aClientOnTheSameMachineGetsATokenOverTheLocalSocketOnly() throws Exception {
        configuration.setNoAuthUser(user.getLogin());
        // not on the socket (TCP, a proxy): the path does not exist
        Answer remote = form(AuthProtocol.LOCAL, "client_id=desk");
        assertThat(remote.status()).isEqualTo(404);
        assertThat(remote.get("error")).isEqualTo("invalid_request");
        assertThat(call("GET", AuthProtocol.LOCAL, null, true).status()).isEqualTo(405);

        Answer issued = call("POST", AuthProtocol.LOCAL, "client_id=desk&client_name=Desk", true);
        assertThat(issued.status()).isEqualTo(200);
        assertThat(issued.json().has("refresh_token")).isFalse();
        String first = issued.get("access_token");
        assertThat(first).startsWith(ApiKeyService.tokenStart(ApiKeyKind.LOCAL));
        assertThat(apiKeyService.authenticate(first).user().getId()).isEqualTo(user.getId());

        // the same client gets a new token in place of the old one: one entry in the user's list
        String second = call("POST", AuthProtocol.LOCAL, "client_id=desk", true).get("access_token");
        assertThat(second).isNotEqualTo(first);
        assertThat(apiKeyService.findClientsForUser()).hasSize(1);
        assertThat(apiKeyService.authenticate(first)).isNull();
        assertThat(apiKeyService.authenticate(second)).isNotNull();

        // a local token is the machine's own: what the administrator offers to other clients does not turn it off
        loginAdmin();
        apiAccessService.save(new ApiAccess(false, false, false, 60, 90));
        loginAs(user);
        assertThat(apiKeyService.authenticate(second)).isNotNull();
        assertThat(call("POST", AuthProtocol.LOCAL, "client_id=other", true).status()).isEqualTo(200);
    }

    @Test
    void theLocalSocketIsRecognisedByItsAddressAndItsMissingPort() {
        assertThat(configuration.isLocalSocket("/tmp/app.sock", -1)).isFalse();
        try {
            configuration.setLocalSocket("/tmp/app/api.sock");
            assertThat(configuration.isLocalSocket("/tmp/app/api.sock", -1)).isTrue();
            assertThat(configuration.isLocalSocket("/tmp/app/../app/api.sock", -1)).isTrue();
            assertThat(configuration.isLocalSocket("/tmp/app/other.sock", -1)).isFalse();
            // a TCP call always has a local port, whatever it says its address is
            assertThat(configuration.isLocalSocket("/tmp/app/api.sock", 8080)).isFalse();
            assertThat(configuration.isLocalSocket("127.0.0.1", -1)).isFalse();
            assertThat(configuration.isLocalSocket("", -1)).isFalse();
            assertThat(configuration.isLocalSocket(null, -1)).isFalse();
        } finally {
            configuration.setLocalSocket(null);
        }
    }

    @Test
    void aRefreshTokenSentASecondTimeLogsTheDeviceOut() throws Exception {
        String refreshGrant = "grant_type=refresh_token&refresh_token=";
        ApiKeyService.Issued issued = apiKeyService.issueDevice("Kitchen Pi", "kitchen-pi");
        ApiKeyService.Issued other = apiKeyService.issueDevice("Phone", "phone");
        Answer renewed = form(AuthProtocol.TOKEN, refreshGrant + issued.refreshToken());
        assertThat(renewed.status()).isEqualTo(200);
        assertThat(renewed.get("refresh_token")).isNotEqualTo(issued.refreshToken());

        // the one that was used already: two hold the device's tokens, so the device is logged out
        Answer again = form(AuthProtocol.TOKEN, refreshGrant + issued.refreshToken());
        assertThat(again.status()).isEqualTo(400);
        assertThat(again.get("error")).isEqualTo("invalid_grant");
        assertThat(apiKeyService.authenticate(renewed.get("access_token"))).isNull();
        assertThat(form(AuthProtocol.TOKEN, refreshGrant + renewed.get("refresh_token")).get("error")).isEqualTo("invalid_grant");
        // the user's other device goes on
        assertThat(apiKeyService.findClientsForUser()).extracting(ApiKey::getName).containsExactly("Phone");
        assertThat(apiKeyService.authenticate(other.accessToken())).isNotNull();
        assertThat(form(AuthProtocol.TOKEN, refreshGrant + other.refreshToken()).status()).isEqualTo(200);
    }

    @Test
    void devicesNobodyApprovesDoNotKeepANewOneOut() throws Exception {
        String grant = "grant_type=" + AuthProtocol.DEVICE_CODE_GRANT + "&device_code=";
        Answer approved = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=real&client_name=Real");
        deviceAuthorizationService.approve(approved.get("user_code"));
        String offer = deviceAuthorizationService.createOffer();
        Answer paired = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=phone&pairing_offer=" + offer);
        Answer first = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=flood");
        Answer last = first;
        for (int i = 0; i < 200; i++) {
            last = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=flood");
            assertThat(last.status()).isEqualTo(200);
        }
        // the one that waited longest went; the last one, the paired one and the approved one are still there
        assertThat(form(AuthProtocol.TOKEN, grant + first.get("device_code")).get("error")).isEqualTo("invalid_grant");
        assertThat(form(AuthProtocol.TOKEN, grant + last.get("device_code")).get("error")).isEqualTo("authorization_pending");
        assertThat(deviceAuthorizationService.waitingForOffer(offer)).isNotNull();
        assertThat(form(AuthProtocol.TOKEN, grant + paired.get("device_code")).get("error")).isEqualTo("authorization_pending");
        assertThat(form(AuthProtocol.TOKEN, grant + approved.get("device_code")).status()).isEqualTo(200);
    }

    @Test
    void aFormThatIsNotValidIsABadRequest() {
        Answer token = form(AuthProtocol.TOKEN, "grant_type=%zz");
        assertThat(token.status()).isEqualTo(400);
        assertThat(token.get("error")).isEqualTo("invalid_request");
        assertThat(form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=a&client_name=50%").status()).isEqualTo(400);
        assertThat(call("POST", AuthProtocol.LOCAL, "client_id=%1", true).status()).isEqualTo(400);
    }

    @Test
    void aDeniedDeviceIsTold() {
        Answer codes = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=car");
        deviceAuthorizationService.deny(codes.get("user_code"));
        Answer denied = form(AuthProtocol.TOKEN, "grant_type=" + AuthProtocol.DEVICE_CODE_GRANT + "&device_code=" + codes.get("device_code"));
        assertThat(denied.get("error")).isEqualTo("access_denied");
        assertThat(form(AuthProtocol.DEVICE_AUTHORIZATION, "client_name=nameless").get("error")).isEqualTo("invalid_request");
        assertThat(form(AuthProtocol.TOKEN, "grant_type=client_credentials").get("error")).isEqualTo("unsupported_grant_type");
        assertThat(call("GET", AuthProtocol.TOKEN, null, false).status()).isEqualTo(405);
    }

    @Test
    void aDeviceThatScannedAPairingOfferIsFoundByTheScreenThatShowedIt() throws Exception {
        String offer = deviceAuthorizationService.createOffer();
        assertThat(deviceAuthorizationService.waitingForOffer(offer)).isNull();
        Answer codes = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=phone&client_name=Phone&pairing_offer=" + offer);
        assertThat(codes.status()).isEqualTo(200);
        DeviceAuthorizationService.Request waiting = deviceAuthorizationService.waitingForOffer(offer);
        assertThat(waiting.clientName()).isEqualTo("Phone");
        assertThat(waiting.userCode()).isEqualTo(codes.get("user_code"));
        // the screen approves it as the user, and the device's next poll gets its tokens
        deviceAuthorizationService.approve(waiting.userCode());
        assertThat(deviceAuthorizationService.waitingForOffer(offer)).isNull();
        Answer tokens = form(AuthProtocol.TOKEN, "grant_type=" + AuthProtocol.DEVICE_CODE_GRANT + "&device_code=" + codes.get("device_code"));
        assertThat(tokens.status()).isEqualTo(200);
    }

    @Test
    void anOfferThatIsNotValidIsRefusedAndAClosedScreenForgetsIt() {
        Answer unknown = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=phone&pairing_offer=nope");
        assertThat(unknown.status()).isEqualTo(400);
        assertThat(unknown.get("error")).isEqualTo("invalid_request");
        String offer = deviceAuthorizationService.createOffer();
        deviceAuthorizationService.forgetOffer(offer);
        assertThat(form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=phone&pairing_offer=" + offer).status()).isEqualTo(400);
        // a code typed as before does not need an offer
        assertThat(form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=phone").status()).isEqualTo(200);
    }

    @Test
    void theDeviceLoginTurnedOffIsUnavailableAndItsTokensStop() throws Exception {
        Answer codes = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=car");
        deviceAuthorizationService.approve(codes.get("user_code"));
        String access = form(AuthProtocol.TOKEN, "grant_type=" + AuthProtocol.DEVICE_CODE_GRANT + "&device_code="
                + codes.get("device_code")).get("access_token");
        assertThat(apiKeyService.authenticate(access)).isNotNull();

        loginAdmin();
        apiAccessService.save(new ApiAccess(true, false, false, 60, 90));
        Answer answer = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=car");
        assertThat(answer.status()).isEqualTo(503);
        assertThat(answer.get("error")).isEqualTo("unavailable");
        assertThat(call("GET", AuthProtocol.OAUTH_METADATA, null, false).status()).isEqualTo(404);
        assertThat(apiKeyService.authenticate(access)).isNull();
        assertThat(endpoint.authInfo(BASE).methods()).containsExactly(AuthMethod.TOKEN);
        assertThat(endpoint.authInfo(BASE).oauth()).isNull();

        apiAccessService.save(new ApiAccess(true, true, false, 60, 90));
        assertThat(apiKeyService.authenticate(access)).as("turned on again, it works again").isNotNull();
        assertThat(endpoint.authInfo(BASE).oauth().verification()).isEqualTo(BASE + "/?device");
    }

    @Test
    void aUserWhoMayNotUseTheApiCannotApproveADeviceUnlessTheApiIsForEveryone() throws Exception {
        User other = createUser();
        loginAs(other);
        Answer codes = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=tablet");
        try {
            deviceAuthorizationService.approve(codes.get("user_code"));
            org.junit.jupiter.api.Assertions.fail("approved without the permission");
        } catch (SecurityException expected) {
            // as it should
        }
        loginAdmin();
        apiAccessService.save(new ApiAccess(true, true, true, 60, 90));
        loginAs(other);
        deviceAuthorizationService.approve(codes.get("user_code"));
        Answer tokens = form(AuthProtocol.TOKEN, "grant_type=" + AuthProtocol.DEVICE_CODE_GRANT + "&device_code=" + codes.get("device_code"));
        assertThat(apiKeyService.authenticate(tokens.get("access_token")).user().getId()).isEqualTo(other.getId());
    }

    @Test
    void theLinksUseThePublicAddressWhenThereIsOne() {
        configuration.setPublicUrl("https://app.example.com/");
        Answer codes = form(AuthProtocol.DEVICE_AUTHORIZATION, "client_id=car");
        assertThat(codes.get("verification_uri")).isEqualTo("https://app.example.com/?device");
    }

    @Test
    void anAppLogsInWithTheLoginAndPassword() throws Exception {
        assertThat(call("GET", AuthProtocol.OAUTH_METADATA, null, false).json().get("grant_types_supported").toString())
                .contains(AuthProtocol.PASSWORD_GRANT);
        String login = user.getLogin();
        Answer wrong = form(AuthProtocol.TOKEN, "grant_type=password&client_id=phone&username=" + login + "&password=nope");
        assertThat(wrong.status()).isEqualTo(400);
        assertThat(wrong.get("error")).isEqualTo("invalid_grant");

        Answer tokens = form(AuthProtocol.TOKEN, "grant_type=password&client_id=phone&client_name=My%20phone&username=" + login
                + "&password=" + DEFAULT_PASSWORD);
        assertThat(tokens.status()).isEqualTo(200);
        ApiKeyService.Principal principal = apiKeyService.authenticate(tokens.get("access_token"));
        assertThat(principal.user().getId()).isEqualTo(user.getId());
        assertThat(principal.key().getKind()).isEqualTo(ApiKeyKind.OAUTH);
        Answer refreshed = form(AuthProtocol.TOKEN, "grant_type=refresh_token&refresh_token=" + tokens.get("refresh_token"));
        assertThat(refreshed.status()).isEqualTo(200);
    }

    @Test
    void thePasswordGrantFollowsTheDeviceLoginAndTheApiPermission() throws Exception {
        User other = createUser();
        Answer refused = form(AuthProtocol.TOKEN, "grant_type=password&client_id=phone&username=" + other.getLogin()
                + "&password=" + DEFAULT_PASSWORD);
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.get("error")).isEqualTo("access_denied");

        loginAdmin();
        apiAccessService.save(new ApiAccess(true, false, false, 60, 90));
        Answer off = form(AuthProtocol.TOKEN, "grant_type=password&client_id=phone&username=" + user.getLogin()
                + "&password=" + DEFAULT_PASSWORD);
        assertThat(off.status()).isEqualTo(503);

        OAuthEndpoint without = new OAuthEndpoint(apiKeyService, apiAccessService, deviceAuthorizationService);
        apiAccessService.save(new ApiAccess(true, true, false, 60, 90));
        ApiResponse unsupported = without.handle("POST", AuthProtocol.TOKEN, ("grant_type=password&client_id=phone&username="
                + user.getLogin() + "&password=" + DEFAULT_PASSWORD).getBytes(StandardCharsets.UTF_8), BASE, false);
        assertThat(unsupported.status()).isEqualTo(400);
        assertThat(unsupported.bodyText()).contains("unsupported_grant_type");
    }
}
