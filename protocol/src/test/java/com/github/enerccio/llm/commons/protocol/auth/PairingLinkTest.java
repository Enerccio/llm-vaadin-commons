package com.github.enerccio.llm.commons.protocol.auth;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PairingLinkTest {

    @Test
    void writesAndReadsTheLink() {
        PairingLink link = new PairingLink("app", "https://h.example:8080/ctx", "a+b/c=");
        assertThat(link.toString()).isEqualTo("app://pair?server=https%3A%2F%2Fh.example%3A8080%2Fctx&offer=a%2Bb%2Fc%3D");
        assertThat(PairingLink.parse(link.toString(), "app")).isEqualTo(link);
        assertThat(PairingLink.parse(link.toString(), null)).isEqualTo(link);
    }

    @Test
    void refusesWhatIsNotALink() {
        assertThat(PairingLink.parse("other://pair?server=s&offer=o", "app")).isNull();
        assertThat(PairingLink.parse("app://open?server=s&offer=o", "app")).isNull();
        assertThat(PairingLink.parse("app://pair?server=s", "app")).isNull();
        assertThat(PairingLink.parse("not a uri", null)).isNull();
        assertThat(PairingLink.parse(null, null)).isNull();
        assertThatThrownBy(() -> new PairingLink("App!", "s", "o")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void schemeOfAnApplicationId() {
        assertThat(PairingLink.schemeOf("Marginalia")).isEqualTo("marginalia");
        assertThat(PairingLink.schemeOf("my_app")).isEqualTo("myapp");
        assertThat(PairingLink.schemeOf("1app")).isEqualTo("app1app");
    }

    @Test
    void verificationUri() {
        assertThat(AuthProtocol.verificationUri("http://h")).isEqualTo("http://h/?device");
    }
}
