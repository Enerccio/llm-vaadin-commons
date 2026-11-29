package com.github.enerccio.llm.commons.domain.service.impl.inference.tokenizer;

import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.github.enerccio.llm.commons.domain.service.impl.inference.OpenAICompatibleInferenceService;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.models.responses.inputtokens.InputTokenCountParams;

/** Counts the tokens with the input token count of the OpenAI Responses API. */
public class OpenAiSdkTokenizerStrategy implements TokenizerStrategy {

    @Override
    public long countTokens(AI aiEntity, String text) throws Exception {
        OpenAICompatible ai = (OpenAICompatible) aiEntity;
        OpenAIClient client = OpenAIOkHttpClient.builder()
                .baseUrl(ai.getUri())
                .apiKey(OpenAICompatibleInferenceService.apiKeyOrPlaceholder(ai))
                .build();

        return client.responses().inputTokens().count(
                new InputTokenCountParams.Builder()
                        .model(ai.getModel())
                        .input(text)
                        .build()
        ).inputTokens();
    }

    @Override
    public String getName() {
        return "OPENAI_SDK";
    }
}