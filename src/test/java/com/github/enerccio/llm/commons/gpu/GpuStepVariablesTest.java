package com.github.enerccio.llm.commons.gpu;

import com.github.enerccio.llm.commons.domain.service.gpu.GpuStepRunner.Step;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The variables of a job in a GPU step: {@code {{model}}}, the filters, what is left alone.
 */
class GpuStepVariablesTest {

    private static Step step(String url, String headers, String body) {
        return new Step("unload {{model}}", url, "POST", headers, body, 10, 0);
    }

    @Test
    void theNameAddressHeadersAndBodyAreFilled() {
        Step filled = step("http://box/{{ model | url }}/unload", "X-Model: {{model}}", "{\"keep\": [\"{{model | strip:openai/}}\"]}")
                .with(Map.of("model", "openai/big 32b"));
        assertThat(filled.name()).isEqualTo("unload openai/big 32b");
        assertThat(filled.url()).isEqualTo("http://box/openai%2Fbig%2032b/unload");
        assertThat(filled.headers()).isEqualTo("X-Model: openai/big 32b");
        assertThat(filled.body()).isEqualTo("{\"keep\": [\"big 32b\"]}");
        assertThat(filled.method()).isEqualTo("POST");
    }

    @Test
    void theFilters() {
        Map<String, String> vars = Map.of("model", "hosted_vllm/org/Model \"q\"");
        assertThat(named("{{model | last}}").with(vars).name()).isEqualTo("Model \"q\"");
        assertThat(named("{{model | strip:openai/}}").with(vars).name()).isEqualTo("hosted_vllm/org/Model \"q\"");
        assertThat(named("{{model | last | json}}").with(vars).name()).isEqualTo("Model \\\"q\\\"");
        assertThat(named("{{model | nosuch}}").with(vars).name()).as("an unknown filter is ignored").isEqualTo("hosted_vllm/org/Model \"q\"");
    }

    private static Step named(String name) {
        return new Step(name, "http://box/x", "POST", null, null, 10, 0);
    }

    @Test
    void aValueCannotChangeTheRequestAroundIt() {
        Map<String, String> vars = Map.of("model", "m\r\nX-Injected: 1&a=\"b\"");
        Step filled = step("http://box/{{model}}/unload", "X-Model: {{model}}", "{\"model\": \"{{model}}\"}").with(vars);
        assertThat(filled.name()).isEqualTo("unload mX-Injected: 1&a=\"b\"");
        assertThat(filled.headers()).as("no line break: one header").isEqualTo("X-Model: mX-Injected: 1&a=\"b\"");
        assertThat(filled.url()).isEqualTo("http://box/mX-Injected:%201%26a%3D%22b%22/unload");
        assertThat(filled.body()).isEqualTo("{\"model\": \"m\\r\\nX-Injected: 1&a=\\\"b\\\"\"}");
        assertThat(step("http://box/{{model | json}}", null, "{\"m\": \"{{model | json}}\"}").with(Map.of("model", "a\"b")).body())
                .as("the json filter is not escaped twice").isEqualTo("{\"m\": \"a\\\"b\"}");
        assertThat(step("http://box/x", "Content-Type: text/plain", "{{model}}").with(vars).body())
                .as("another body gets the value as it is").isEqualTo("m\r\nX-Injected: 1&a=\"b\"");
    }

    @Test
    void aMissingVariableIsEmptyAndOtherBracesStay() {
        Step filled = step("http://box/x", null, "{\"a\": {\"b\": 1}} {{ lock }} {{model}}").with(Map.of());
        assertThat(filled.body()).isEqualTo("{\"a\": {\"b\": 1}}  ");
        assertThat(step("http://box/x", null, null).with(Map.of("model", "m")).headers()).isNull();
    }
}
