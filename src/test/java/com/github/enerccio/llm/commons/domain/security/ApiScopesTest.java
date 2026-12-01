package com.github.enerccio.llm.commons.domain.security;

import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.ApiScopes;
import com.github.enerccio.llm.commons.domain.security.model.PlatformScope;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.LocalizationKey;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The scopes of the platform and those an application or an extension registers. */
class ApiScopesTest {

    /** A scope of an application. */
    enum AppScope implements ApiScope {
        PUBLISH, PUBLISH_ALL;

        @Override
        public boolean isAdministration() {
            return false;
        }

        @Override
        public LocalizationKey label() {
            return L.LABEL_KEY;
        }

        @Override
        public Set<ApiScope> implies() {
            return this == PUBLISH_ALL ? Set.of(PUBLISH, ApiScope.WRITE) : Set.of();
        }
    }

    /** Another one with a name that is taken. */
    enum Clash implements ApiScope {
        READ;

        @Override
        public boolean isAdministration() {
            return false;
        }

        @Override
        public LocalizationKey label() {
            return L.LABEL_KEY;
        }

        @Override
        public Set<ApiScope> implies() {
            return Set.of();
        }
    }

    @Test
    void theConstantsAreThePlatformsScopes() {
        // the interface's constants are read from the enum: never null, whichever class was loaded first
        assertThat(ApiScope.READ).isSameAs(PlatformScope.READ);
        assertThat(ApiScope.EXTENSIONS).isSameAs(PlatformScope.EXTENSIONS);
        assertThat(ApiScope.values()).startsWith(PlatformScope.values());
        assertThat(ApiScope.valueOf("WRITE")).isSameAs(PlatformScope.WRITE);
        assertThatThrownBy(() -> ApiScope.valueOf("NOPE")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anApplicationRegistersItsScopesWhichImplyOthers() {
        ApiScopes.register(AppScope.values());
        try {
            ApiScopes.register(AppScope.values());
            assertThat(ApiScopes.find("PUBLISH")).isSameAs(AppScope.PUBLISH);
            assertThat(ApiScope.normalized(List.of(AppScope.PUBLISH_ALL)))
                    .containsExactly(PlatformScope.READ, PlatformScope.WRITE, AppScope.PUBLISH, AppScope.PUBLISH_ALL);
            assertThatThrownBy(() -> ApiScopes.register(Clash.READ)).isInstanceOf(IllegalArgumentException.class);
        } finally {
            ApiScopes.unregister(AppScope.values());
        }
        assertThat(ApiScopes.find("PUBLISH")).isNull();
        ApiScopes.unregister(PlatformScope.READ);
        assertThat(ApiScopes.find("READ")).as("the platform's stay").isSameAs(PlatformScope.READ);
    }

    @Test
    void theScopesOfDevicesHaveNoAdministration() {
        Set<ApiScope> before = ApiScopes.deviceScopes();
        try {
            assertThat(before).containsExactly(PlatformScope.READ, PlatformScope.WRITE);
            ApiScopes.setDeviceScopes(List.of(PlatformScope.WRITE, PlatformScope.UPDATE));
            assertThat(ApiScopes.deviceScopes()).containsExactly(PlatformScope.READ, PlatformScope.WRITE);
            ApiScopes.setDeviceScopes(List.of(PlatformScope.READ));
            assertThat(ApiScopes.deviceScopes()).containsExactly(PlatformScope.READ);
        } finally {
            ApiScopes.setDeviceScopes(before);
        }
    }
}
