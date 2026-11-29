package com.github.enerccio.llm.commons.utils;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class BuildInfoTest {

    private static Properties props(String... keyValues) {
        Properties p = new Properties();
        for (int i = 0; i < keyValues.length; i += 2) {
            p.setProperty(keyValues[i], keyValues[i + 1]);
        }
        return p;
    }

    @Test
    void versionAndCommit() {
        BuildInfo info = new BuildInfo(
                props("llmc-version", "1.4.0", "llmc-build-timestamp", "2026-10-17T10:00:00Z"),
                props("git.commit.id.abbrev", "93ec118", "git.commit.id.full", "93ec118ac6fed4eed3ec9d565aef8a961a9724a1"));

        assertThat(info.getShortText()).isEqualTo("1.4.0 (93ec118)");
        assertThat(info.getDetailText()).contains("1.4.0", "93ec118ac6fed4eed3ec9d565aef8a961a9724a1", "2026-10-17T10:00:00Z");
    }

    @Test
    void unfilteredPlaceholderIsNoVersion() {
        BuildInfo info = new BuildInfo(
                props("llmc-version", "${project.version}"),
                props("git.commit.id.abbrev", "93ec118"));

        assertThat(info.getVersion()).isEqualTo(BuildInfo.UNKNOWN_VERSION);
        assertThat(info.getShortText()).isEqualTo("dev (93ec118)");
    }

    @Test
    void missingGitInformationShowsOnlyTheVersion() {
        BuildInfo info = new BuildInfo(props("llmc-version", "1.4.0"), new Properties());

        assertThat(info.getShortText()).isEqualTo("1.4.0");
        assertThat(info.getCommit()).isNull();
    }

    @Test
    void nameAndKeysOfAnotherApplication() {
        BuildInfo info = new BuildInfo("Example", props("example-version", "0.3.0", "example-build-timestamp", "2026-11-01T10:00:00Z"),
                "example", props("git.commit.id.abbrev", "abc1234"));

        assertThat(info.getName()).isEqualTo("Example");
        assertThat(info.getNamedShortText()).isEqualTo("Example 0.3.0 (abc1234)");
        assertThat(info.getDetailText()).startsWith("Example 0.3.0").contains("2026-11-01T10:00:00Z");
    }

    @Test
    void neutralNameAndIdByDefault() {
        BuildInfo info = new BuildInfo(props("llmc-version", "1.4.0"), new Properties());

        assertThat(info.getNamedShortText()).isEqualTo("LLM Vaadin Commons 1.4.0");
        assertThat(info.getId()).isEqualTo("llmc");
        assertThat(info.setting("staleSaves")).isEqualTo("llmc.staleSaves");
        assertThat(info.getManualSite()).isEmpty();
        assertThat(info.getApiKeyPrefix()).isEqualTo("llmc");
    }

    @Test
    void theBuildNamesItsApplication() {
        BuildInfo info = new BuildInfo(props("application-name", "Example", "application-id", "example",
                "application-manual", "https://example.org/manual", "application-api-key-prefix", "ex",
                "example-version", "1.9.1"), new Properties());

        assertThat(info.getNamedShortText()).isEqualTo("Example 1.9.1");
        assertThat(info.getId()).isEqualTo("example");
        assertThat(info.getManualSite()).isEqualTo("https://example.org/manual/");
        assertThat(info.getApiKeyPrefix()).isEqualTo("ex");
    }

    @Test
    void installedBuildIsTheCurrentOne() {
        BuildInfo previous = BuildInfo.current();
        try {
            BuildInfo example = BuildInfo.load("Example", "no/such/resource.properties", "example", "no/such/git.properties",
                    getClass().getClassLoader());
            BuildInfo.install(example);
            assertThat(BuildInfo.current()).isSameAs(example);
            assertThat(BuildInfo.current().getVersion()).isEqualTo(BuildInfo.UNKNOWN_VERSION);
        } finally {
            BuildInfo.install(previous);
        }
    }

}
