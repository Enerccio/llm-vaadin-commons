package com.github.enerccio.llm.commons.api;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Which calls without credentials are the server's own: sent to one of its own names, and not by a page of another site.
 */
class ApiCallOriginTest {

    private static boolean own(String origin, String host, String fetchSite, String publicUrl) {
        ApiConfiguration configuration = new ApiConfiguration();
        configuration.setPublicUrl(publicUrl);
        return new ApiCallOrigin(origin, host, fetchSite, false).isOwn(configuration);
    }

    @Test
    void aProgramOnALocalNameOrAnAddressIsOwn() {
        assertThat(own(null, "localhost:8080", null, null)).isTrue();
        assertThat(own(null, "LOCALHOST", null, null)).isTrue();
        assertThat(own(null, "app.localhost:8080", null, null)).isTrue();
        assertThat(own(null, "127.0.0.1:8080", null, null)).isTrue();
        assertThat(own(null, "[::1]:8080", null, null)).isTrue();
        assertThat(own(null, "192.168.1.20:8080", null, null)).isTrue();
        assertThat(own(null, null, null, null)).isTrue();
    }

    @Test
    void aNameThatIsNotTheServersIsRefused() {
        assertThat(own(null, "rebind.example:8080", null, null)).isFalse();
        assertThat(own(null, "localhost.example", null, null)).isFalse();
        assertThat(own(null, "127.0.0.1.example", null, null)).isFalse();
        assertThat(own(null, "1.2.3", null, null)).isFalse();
        assertThat(own(null, "999.1.1.1", null, null)).isFalse();
        assertThat(own(null, "app.example.com", null, "https://other.example.com")).isFalse();
    }

    @Test
    void theHostOfThePublicUrlIsOwn() {
        assertThat(own(null, "app.example.com", null, "https://app.example.com")).isTrue();
        assertThat(own(null, "App.Example.com:8443", null, "https://app.example.com/")).isTrue();
        assertThat(own("https://app.example.com", "app.example.com", "same-origin", "https://app.example.com")).isTrue();
        // behind a proxy that passes another Host on: the origin is the public one
        assertThat(own("https://app.example.com", "127.0.0.1:8080", null, "https://app.example.com")).isTrue();
        assertThat(own("http://app.example.com", "127.0.0.1:8080", null, "https://app.example.com")).isFalse();
    }

    @Test
    void aPageOfAnotherSiteIsRefused() {
        assertThat(own("https://evil.example", "localhost:8080", null, null)).isFalse();
        assertThat(own("http://localhost:3000", "localhost:8080", null, null)).isFalse();
        assertThat(own("null", "localhost:8080", null, null)).isFalse();
        assertThat(own("", "localhost:8080", null, null)).isFalse();
        assertThat(own(null, "localhost:8080", "cross-site", null)).isFalse();
        assertThat(own(null, "localhost:8080", "same-site", null)).isFalse();
    }

    @Test
    void theServersOwnPageIsOwn() {
        assertThat(own("http://localhost:8080", "localhost:8080", "same-origin", null)).isTrue();
        assertThat(own("http://LOCALHOST:8080", "localhost:8080", null, null)).isTrue();
        assertThat(own(null, "localhost:8080", "none", null)).isTrue();
    }

    @Test
    void theLocalSocketIsAlwaysOwn() {
        assertThat(new ApiCallOrigin("https://evil.example", "evil.example", "cross-site", true).isOwn(new ApiConfiguration())).isTrue();
        assertThat(ApiCallOrigin.INTERNAL.isOwn(null)).isTrue();
    }
}
