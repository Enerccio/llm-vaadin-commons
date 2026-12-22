package com.github.enerccio.llm.commons.domain.security;

import com.github.enerccio.llm.commons.api.ApiConfiguration;
import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.model.ApiKeyKind;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.ApiScopes;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;
import com.github.enerccio.llm.commons.domain.security.model.ApiKey;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService.CreatedKey;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService.Principal;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Date;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The keys of the HTTP API: who may have them, what is stored of them and when they stop working.
 */
class ApiKeyServiceTest extends PlatformTestBase {

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private ApiAccessService apiAccessService;

    @Autowired
    private ApiConfiguration configuration;

    private User apiUser() throws Exception {
        User user = createUser();
        setPermission(user, PermissionType.API, true);
        return loginAs(user);
    }

    @Test
    void aUserWithoutThePermissionCannotCreateKeys() throws Exception {
        login();
        assertThatThrownBy(() -> apiKeyService.create("script", Set.of(ApiScope.READ), null)).isInstanceOf(SecurityException.class);
    }

    @Test
    void theKeyIsGivenOnceAndOnlyItsHashIsStored() throws Exception {
        User user = apiUser();
        CreatedKey created = apiKeyService.create("  script  ", Set.of(ApiScope.WRITE), null);

        assertThat(created.token()).startsWith(ApiKeyService.tokenStart() + created.key().getKeyPrefix() + "_");
        ApiKey stored = apiKeyService.findForUser(created.key().getUuid());
        assertThat(stored.getName()).isEqualTo("script");
        assertThat(stored.getScopes()).as("write brings read").containsExactlyInAnyOrder(ApiScope.READ, ApiScope.WRITE);
        assertThat(stored.getSecretHash()).hasSize(64).doesNotContain(created.token());
        assertThat(stored.getOwner().getId()).isEqualTo(user.getId());

        Principal principal = apiKeyService.authenticate(created.token());
        assertThat(principal).isNotNull();
        assertThat(principal.user().getId()).isEqualTo(user.getId());
        assertThat(principal.scopes()).containsExactlyInAnyOrder(ApiScope.READ, ApiScope.WRITE);
        assertThat(apiKeyService.findForUser(created.key().getUuid()).getLastUsed()).isNotNull();
    }

    @Test
    void wrongAndMalformedKeysAreRefused() throws Exception {
        apiUser();
        CreatedKey created = apiKeyService.create("script", Set.of(ApiScope.READ), null);

        assertThat(apiKeyService.authenticate(created.token() + "x")).isNull();
        assertThat(apiKeyService.authenticate(created.token().substring(0, created.token().length() - 1))).isNull();
        assertThat(apiKeyService.authenticate(null)).isNull();
        assertThat(apiKeyService.authenticate("")).isNull();
        assertThat(apiKeyService.authenticate(ApiKeyService.tokenStart())).isNull();
        assertThat(apiKeyService.authenticate(ApiKeyService.tokenStart() + "short_secret")).isNull();
        assertThat(apiKeyService.authenticate("Bearer " + created.token())).isNull();
    }

    @Test
    void aRevokedKeyStopsWorking() throws Exception {
        apiUser();
        CreatedKey created = apiKeyService.create("script", Set.of(ApiScope.READ), null);

        assertThat(apiKeyService.revoke(created.key().getUuid())).isTrue();
        assertThat(apiKeyService.authenticate(created.token())).isNull();
        assertThat(apiKeyService.findAllForUser()).noneMatch(k -> k.getUuid().equals(created.key().getUuid()));
        assertThat(apiKeyService.revoke(created.key().getUuid())).isFalse();
    }

    @Test
    void aUserCannotRevokeTheKeyOfAnother() throws Exception {
        apiUser();
        CreatedKey created = apiKeyService.create("script", Set.of(ApiScope.READ), null);

        apiUser();
        assertThat(apiKeyService.revoke(created.key().getUuid())).isFalse();
        assertThat(apiKeyService.authenticate(created.token())).isNotNull();

        loginAdmin();
        assertThat(apiKeyService.revoke(created.key().getUuid())).as("an administrator can").isTrue();
        assertThat(apiKeyService.authenticate(created.token())).isNull();
    }

    @Test
    void anExpiredKeyStopsWorking() throws Exception {
        apiUser();
        assertThatThrownBy(() -> apiKeyService.create("old", Set.of(ApiScope.READ), new Date(System.currentTimeMillis() - 1000)))
                .isInstanceOf(IllegalArgumentException.class);

        CreatedKey created = apiKeyService.create("short", Set.of(ApiScope.READ), new Date(System.currentTimeMillis() + 60_000));
        assertThat(apiKeyService.authenticate(created.token())).isNotNull();

        ApiKey stored = apiKeyService.findForUser(created.key().getUuid());
        stored.setExpires(new Date(System.currentTimeMillis() - 1));
        apiKeyService.save(stored);
        assertThat(apiKeyService.authenticate(created.token())).isNull();
    }

    @Test
    void takingThePermissionAwayStopsTheKeys() throws Exception {
        User user = apiUser();
        CreatedKey created = apiKeyService.create("script", Set.of(ApiScope.WRITE), null);
        assertThat(apiKeyService.authenticate(created.token())).isNotNull();

        setPermission(user, PermissionType.API, false);
        assertThat(apiKeyService.authenticate(created.token())).isNull();
    }

    @Test
    void onlyAnAdministratorGivesAdministrationScopesAndTheyLastOnlyWhileTheOwnerIsOne() throws Exception {
        apiUser();
        assertThatThrownBy(() -> apiKeyService.create("update", Set.of(ApiScope.UPDATE), null)).isInstanceOf(SecurityException.class);
        assertThatThrownBy(() -> apiKeyService.create("mixed", Set.of(ApiScope.READ, ApiScope.EXTENSIONS), null))
                .isInstanceOf(SecurityException.class);

        User admin = loginAdmin();
        CreatedKey created = apiKeyService.create("deploy", Set.of(ApiScope.READ, ApiScope.EXTENSIONS), null);
        assertThat(apiKeyService.authenticate(created.token()).scopes()).containsExactlyInAnyOrder(ApiScope.READ, ApiScope.EXTENSIONS);

        User stored = userService.find(admin.getId());
        stored.setAdmin(false);
        userService.save(stored);
        // no longer an administrator, and no API permission either
        assertThat(apiKeyService.authenticate(created.token())).isNull();
        setPermission(stored, PermissionType.API, true);
        assertThat(apiKeyService.authenticate(created.token()).scopes()).as("the administration scopes are dropped")
                .containsExactly(ApiScope.READ);
    }

    @Test
    void aKeyNeedsAScopeAndTakesAnyCombination() throws Exception {
        apiUser();
        assertThatThrownBy(() -> apiKeyService.create("nothing", Set.of(), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> apiKeyService.create("nothing", null, null)).isInstanceOf(IllegalArgumentException.class);

        loginAdmin();
        CreatedKey all = apiKeyService.create("all", ApiScope.values(), null);
        assertThat(apiKeyService.authenticate(all.token()).scopes()).containsExactlyInAnyOrderElementsOf(ApiScope.values());
        CreatedKey update = apiKeyService.create("update only", Set.of(ApiScope.UPDATE), null);
        assertThat(apiKeyService.authenticate(update.token()).scopes()).containsExactly(ApiScope.UPDATE);
    }

    @Test
    void theNameIsNeeded() throws Exception {
        apiUser();
        assertThatThrownBy(() -> apiKeyService.create(" ", Set.of(ApiScope.READ), null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> apiKeyService.create("x".repeat(101), Set.of(ApiScope.READ), null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aKeyCanBeChangedAndKeepsItsText() throws Exception {
        apiUser();
        CreatedKey created = apiKeyService.create("script", Set.of(ApiScope.READ), null);
        Date later = new Date(System.currentTimeMillis() + 3_600_000);

        ApiKey changed = apiKeyService.update(created.key().getUuid(), " renamed ", Set.of(ApiScope.WRITE), later);
        assertThat(changed.getName()).isEqualTo("renamed");
        ApiKey stored = apiKeyService.findForUser(created.key().getUuid());
        assertThat(stored.getScopes()).containsExactlyInAnyOrder(ApiScope.READ, ApiScope.WRITE);
        assertThat(stored.getExpires()).isEqualTo(later);
        assertThat(apiKeyService.authenticate(created.token()).scopes()).containsExactlyInAnyOrder(ApiScope.READ, ApiScope.WRITE);

        assertThatThrownBy(() -> apiKeyService.update(created.key().getUuid(), "x", Set.of(), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> apiKeyService.update(created.key().getUuid(), " ", Set.of(ApiScope.READ), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> apiKeyService.update(created.key().getUuid(), "x", Set.of(ApiScope.READ),
                new Date(System.currentTimeMillis() - 1000))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> apiKeyService.update(created.key().getUuid(), "x", Set.of(ApiScope.UPDATE), null))
                .isInstanceOf(SecurityException.class);

        assertThat(apiKeyService.update(created.key().getUuid(), "forever", Set.of(ApiScope.READ), null).getExpires()).isNull();
    }

    @Test
    void anExpiredKeyKeepsItsExpiryAndOthersCannotChangeIt() throws Exception {
        apiUser();
        CreatedKey created = apiKeyService.create("short", Set.of(ApiScope.READ), new Date(System.currentTimeMillis() + 60_000));
        ApiKey stored = apiKeyService.findForUser(created.key().getUuid());
        Date past = new Date(System.currentTimeMillis() - 1000);
        stored.setExpires(past);
        apiKeyService.save(stored);

        apiKeyService.update(created.key().getUuid(), "renamed", Set.of(ApiScope.READ), past);
        assertThat(apiKeyService.authenticate(created.token())).as("still expired").isNull();

        apiUser();
        assertThatThrownBy(() -> apiKeyService.update(created.key().getUuid(), "mine", Set.of(ApiScope.READ), null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anAdministrationScopeTheKeyHasStaysWhenItsOwnerIsNoLongerAnAdministrator() throws Exception {
        User admin = loginAdmin();
        CreatedKey created = apiKeyService.create("deploy", Set.of(ApiScope.READ, ApiScope.EXTENSIONS), null);
        User stored = userService.find(admin.getId());
        stored.setAdmin(false);
        userService.save(stored);
        setPermission(stored, PermissionType.API, true);
        loginAs(stored);

        apiKeyService.update(created.key().getUuid(), "deploy", Set.of(ApiScope.READ, ApiScope.EXTENSIONS), null);
        assertThatThrownBy(() -> apiKeyService.update(created.key().getUuid(), "deploy", Set.of(ApiScope.UPDATE), null))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    void keysTurnedOffAreNotMadeAndStopWorkingUntilTurnedOnAgain() throws Exception {
        apiUser();
        CreatedKey created = apiKeyService.create("script", Set.of(ApiScope.READ), null);
        User user = currentUserForTest();
        loginAdmin();
        apiAccessService.save(new ApiAccess(false, false, false, 60, 90));
        try {
            loginAs(user);
            assertThat(apiKeyService.authenticate(created.token())).isNull();
            assertThatThrownBy(() -> apiKeyService.create("other", Set.of(ApiScope.READ), null)).isInstanceOf(IllegalStateException.class);
        } finally {
            loginAdmin();
            apiAccessService.save(ApiAccess.DEFAULT);
        }
        assertThat(apiKeyService.authenticate(created.token())).isNotNull();
    }

    @Test
    void theTokenOfAClientIsNotAKeyAndItsTextWorksOnlyAsItsKind() throws Exception {
        User user = apiUser();
        ApiKeyService.Issued local = apiKeyService.issueLocal("Desk", "desk");
        assertThat(local.key().getKind()).isEqualTo(ApiKeyKind.LOCAL);
        assertThat(local.refreshToken()).isNull();
        Principal principal = apiKeyService.authenticate(local.accessToken());
        assertThat(principal.method()).isEqualTo(AuthMethod.OAUTH);
        assertThat(principal.scopes()).containsExactlyElementsOf(ApiScopes.deviceScopes());
        // the same secret under the start of another kind is refused
        String asKey = ApiKeyService.tokenStart(ApiKeyKind.KEY) + local.accessToken().substring(ApiKeyService.tokenStart(ApiKeyKind.LOCAL).length());
        assertThat(apiKeyService.authenticate(asKey)).isNull();
        assertThatThrownBy(() -> apiKeyService.update(local.key().getUuid(), "x", Set.of(ApiScope.READ), null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(apiKeyService.findClientsForUser()).extracting(ApiKey::getKind).containsExactly(ApiKeyKind.LOCAL);
        assertThat(principal.user().getId()).isEqualTo(user.getId());
    }

    @Test
    void withoutCredentialsACallIsLetInOnlyWhenNoAuthIsOn() throws Exception {
        User user = apiUser();
        assertThat(apiKeyService.authenticateHeader(null)).isNull();
        configuration.setNoAuth(true);
        configuration.setNoAuthUser(user.getLogin());
        try {
            Principal principal = apiKeyService.authenticateHeader(null);
            assertThat(principal.user().getId()).isEqualTo(user.getId());
            assertThat(principal.method()).isEqualTo(AuthMethod.NONE);
            assertThat(principal.key()).isNull();
            // a credential that is sent must be valid, also when no auth is on
            assertThat(apiKeyService.authenticateHeader("Bearer nope")).isNull();
            assertThat(apiKeyService.authenticateHeader("Basic abc")).isNull();
            CreatedKey created = apiKeyService.create("script", Set.of(ApiScope.READ), null);
            assertThat(apiKeyService.authenticateHeader("Bearer " + created.token()).method()).isEqualTo(AuthMethod.TOKEN);
        } finally {
            configuration.setNoAuth(false);
            configuration.setNoAuthUser(null);
        }
    }

    @Test
    void aDeviceWhoseRefreshTokenExpiredMakesRoomForANewOne() throws Exception {
        User user = apiUser();
        loginAdmin();
        apiAccessService.save(new ApiAccess(true, true, false, 60, 90));
        try {
            loginAs(user);
            ApiKeyService.Issued first = apiKeyService.issueDevice("Phone", "app");
            for (int i = 1; i < ApiKeyService.MAX_CLIENTS_PER_USER; i++) {
                apiKeyService.issueDevice("Phone", "app");
            }
            assertThatThrownBy(() -> apiKeyService.issueDevice("Phone", "app")).isInstanceOf(IllegalArgumentException.class);

            ApiKey refreshKey = apiKeyService.findForUser(first.key().getPartner());
            assertThat(refreshKey.getKind()).isEqualTo(ApiKeyKind.REFRESH);
            refreshKey.setExpires(new Date(System.currentTimeMillis() - 1000));
            apiKeyService.save(refreshKey);

            ApiKeyService.Issued next = apiKeyService.issueDevice("Phone", "app");
            assertThat(apiKeyService.authenticate(next.accessToken())).isNotNull();
            assertThat(apiKeyService.authenticate(first.accessToken())).as("deleted with its refresh token").isNull();
            assertThat(apiKeyService.findClientsForUser()).hasSize(ApiKeyService.MAX_CLIENTS_PER_USER)
                    .extracting(ApiKey::getUuid).doesNotContain(first.key().getUuid());
            assertThat(apiKeyService.findAllForUser()).filteredOn(k -> !k.isDeleted())
                    .hasSize(2 * ApiKeyService.MAX_CLIENTS_PER_USER);
        } finally {
            loginAdmin();
            apiAccessService.save(ApiAccess.DEFAULT);
        }
    }

    private User currentUserForTest() throws Exception {
        return userService.find(currentUser.getId());
    }
}
