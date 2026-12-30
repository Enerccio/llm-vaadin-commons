package com.github.enerccio.llm.commons.domain.service.impl.inference;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Which addresses are OpenRouter's: its reasoning settings have other names. */
class OpenRouterAddressTest {

    @Test
    void onlyTheHostCounts() {
        assertThat(OpenAICompatibleInferenceService.isOpenRouter("https://openrouter.ai/api/v1")).isTrue();
        assertThat(OpenAICompatibleInferenceService.isOpenRouter("https://eu.OpenRouter.ai/api/v1")).isTrue();
        assertThat(OpenAICompatibleInferenceService.isOpenRouter("http://localhost:8080/openrouter.ai/v1")).isFalse();
        assertThat(OpenAICompatibleInferenceService.isOpenRouter("https://notopenrouter.ai/v1")).isFalse();
        assertThat(OpenAICompatibleInferenceService.isOpenRouter("not an address")).isFalse();
        assertThat(OpenAICompatibleInferenceService.isOpenRouter(null)).isFalse();
    }
}
