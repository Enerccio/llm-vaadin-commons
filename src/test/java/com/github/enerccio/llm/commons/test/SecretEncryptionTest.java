package com.github.enerccio.llm.commons.test;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.service.InferenceServices;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link Configuration#encrypt} / {@link Configuration#decrypt} and the {@code protectSecret} / {@code revealSecret} of
 * {@link InferenceServices} that extensions use: a round trip, a fresh IV every time, a secret that only starts with
 * {@code enc:} is encrypted too, an encrypted one is not encrypted twice, a value changed or made with another key reads as
 * none, and a new installation key is 256 random bits.
 */
class SecretEncryptionTest extends PlatformTestBase {

    @Autowired
    private Configuration configuration;

    @Test
    void aSecretThatStartsWithThePrefixIsEncrypted() {
        String typed = "enc:my-secret";
        String stored = configuration.encrypt(typed);
        assertThat(stored).isNotEqualTo(typed).startsWith("enc:");
        assertThat(configuration.decrypt(stored)).isEqualTo(typed);
    }

    @Test
    void anEncryptedValueIsNotEncryptedTwice() {
        String stored = configuration.encrypt("sk-123");
        assertThat(configuration.encrypt(stored)).isEqualTo(stored);
        assertThat(configuration.decrypt(stored)).isEqualTo("sk-123");
    }

    @Test
    void aValueOfAnotherKeyStaysAsItIs() {
        String foreign = "enc:" + Base64.getEncoder().encodeToString(new byte[40]);
        assertThat(configuration.encrypt(foreign)).isEqualTo(foreign);
    }

    @Test
    void theKeyIs256RandomBits() throws Exception {
        String key = Files.readString(new File(configuration.getFolder(), Configuration.SECRET_KEY_FILE).toPath()).trim();
        assertThat(Base64.getDecoder().decode(key)).hasSize(32);
    }

    @Test
    void aRoundTripWithAFreshIvEveryTime() {
        String first = configuration.encrypt("sk-secret");
        String second = configuration.encrypt("sk-secret");

        assertThat(first).isNotEqualTo(second).doesNotContain("sk-secret");
        assertThat(configuration.decrypt(first)).isEqualTo("sk-secret");
        assertThat(configuration.decrypt(second)).isEqualTo("sk-secret");
    }

    @Test
    void plainAndEmptyValuesPassThrough() {
        assertThat(configuration.encrypt(null)).isNull();
        assertThat(configuration.encrypt("")).isEmpty();
        assertThat(configuration.decrypt(null)).isNull();
        assertThat(configuration.decrypt("plain text")).as("stored before encryption").isEqualTo("plain text");
    }

    @Test
    void aChangedValueReadsAsNone() {
        String stored = configuration.encrypt("sk-secret");
        byte[] data = Base64.getDecoder().decode(stored.substring("enc:".length()));
        data[data.length - 1] ^= 1;

        assertThat(configuration.decrypt("enc:" + Base64.getEncoder().encodeToString(data))).isNull();
        assertThat(configuration.decrypt("enc:not base64 at all")).isNull();
    }

    @Test
    void aValueOfAnotherInstallationReadsAsNone(@TempDir Path other) throws Exception {
        Configuration elsewhere = new Configuration();
        elsewhere.setFolder(other.toFile());
        elsewhere.afterPropertiesSet();

        assertThat(elsewhere.decrypt(configuration.encrypt("sk-secret"))).isNull();
    }

    @Test
    void extensionsProtectAndRevealThroughTheInferenceServices() {
        String stored = inferenceServices.protectSecret("sk-extension");

        assertThat(stored).startsWith("enc:").doesNotContain("sk-extension");
        assertThat(inferenceServices.revealSecret(stored)).isEqualTo("sk-extension");
    }
}
