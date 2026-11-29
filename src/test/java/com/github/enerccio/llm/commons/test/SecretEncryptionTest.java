package com.github.enerccio.llm.commons.test;

import com.github.enerccio.llm.commons.Configuration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.io.File;
import java.nio.file.Files;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link Configuration#encrypt}: a secret that only starts with {@code enc:} is encrypted too, an encrypted one is not
 * encrypted twice, and a new installation key is 256 random bits.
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
}
