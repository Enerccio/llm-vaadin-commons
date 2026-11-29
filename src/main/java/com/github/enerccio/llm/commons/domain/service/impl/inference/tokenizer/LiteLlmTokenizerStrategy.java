package com.github.enerccio.llm.commons.domain.service.impl.inference.tokenizer;

import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.OpenAICompatible;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

/** Counts the tokens with the {@code /tokenize} endpoint of a LiteLLM proxy. */
public class LiteLlmTokenizerStrategy implements TokenizerStrategy {

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Override
    public long countTokens(AI aiEntity, String text) throws Exception {
        OpenAICompatible ai = (OpenAICompatible) aiEntity;
        String baseUri = ai.getUri().replaceAll("/v1/?$", "").replaceAll("/+$", "");
        URI tokenizeUri = URI.create(baseUri + "/tokenize");

        JsonObject jsonBody = new JsonObject();
        jsonBody.addProperty("model", ai.getModel());
        jsonBody.addProperty("input", text);

        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(tokenizeUri)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody.toString()));

        if (ai.getApiKey() != null && !ai.getApiKey().isBlank()) {
            builder.header("Authorization", "Bearer " + ai.getApiKey());
        }

        HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());

        if (response.statusCode() != 200) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }

        JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
        
        // LiteLLM returns either {"count": 123} or an array of tokens
        if (json.has("count")) {
            return json.get("count").getAsLong();
        } else if (json.has("tokens")) {
            return json.getAsJsonArray("tokens").size();
        }

        throw new IllegalStateException("Unrecognized response payload from LiteLLM /tokenize");
    }

    @Override
    public String getName() {
        return "LITELLM_NATIVE";
    }
}