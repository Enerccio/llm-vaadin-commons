package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.converter.EncryptedStringConverter;
import com.github.enerccio.llm.commons.domain.collections.ReasoningPassthrough;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import com.google.gson.JsonObject;
import jakarta.persistence.*;

/** An AI behind an OpenAI-compatible API: the base URI, the model, the key and the request options. */
@Entity
@Table(name = "ais_openaicompat")
public class OpenAICompatible extends AI {

    @Lob
    private String uri;

    @Lob
    private String model;

    @Lob
    @Convert(converter = EncryptedStringConverter.class)
    private String apiKey;

    @Lob
    private String modelName;

    /** Seconds to wait for the provider; null uses the default of the inference service. */
    @Transient
    @ExtendedAttribute
    private Integer requestTimeoutSeconds;

    /** Retries after 429 / 5xx / connection errors; null uses the default of the inference service. */
    @Transient
    @ExtendedAttribute
    private Integer maxRetries;

    /**
     * How the tokens are counted: null is automatic (the tokenizer endpoints of the server are tried, then a local estimate),
     * otherwise the name of one tokenizer strategy or {@code ext:} and the id of a tokenizer of a plugin, see
     * {@code TokenizerService.getChoices}.
     */
    /**
     * Whether the thinking of the model is sent back to it: never (the default), between the tool calls of one turn, or always. See
     * {@link ReasoningPassthrough}.
     */
    @Transient
    @ExtendedAttribute
    private ReasoningPassthrough reasoningPassthrough;

    @Transient
    @ExtendedAttribute
    private String tokenizer;

    @Transient
    @ExtendedAttribute(inject = true, injectPrefix = "additionalParameters")
    private JsonObject additionalParameters = new JsonObject();

    /** The base URI of the API. */
    public String getUri() {
        return uri;
    }

    /** Sets the base URI of the API. */
    public void setUri(String uri) {
        this.uri = uri;
    }

    /** The id of the model sent with the requests. */
    public String getModel() {
        return model;
    }

    /** Sets the id of the model sent with the requests. */
    public void setModel(String model) {
        this.model = model;
    }

    /** The API key, stored encrypted; {@code null} for none. */
    public String getApiKey() {
        return apiKey;
    }

    /** Sets the API key. */
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    /** The name the model is shown with, {@code null} for its id. */
    public String getModelName() {
        return modelName;
    }

    /** Sets the name the model is shown with. */
    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    /** Parameters added to every request as they are. */
    public JsonObject getAdditionalParameters() {
        return additionalParameters;
    }

    /** Sets the parameters added to every request. */
    public void setAdditionalParameters(JsonObject additionalParameters) {
        this.additionalParameters = additionalParameters;
    }

    /** Seconds to wait for the provider, {@code null} for the default of the inference service. */
    public Integer getRequestTimeoutSeconds() {
        return requestTimeoutSeconds;
    }

    /** Sets the seconds to wait for the provider. */
    public void setRequestTimeoutSeconds(Integer requestTimeoutSeconds) {
        this.requestTimeoutSeconds = requestTimeoutSeconds;
    }

    /** Retries after 429, 5xx and connection errors, {@code null} for the default of the inference service. */
    public Integer getMaxRetries() {
        return maxRetries;
    }

    /** Sets the retries after failed requests. */
    public void setMaxRetries(Integer maxRetries) {
        this.maxRetries = maxRetries;
    }

    /** Never null: {@link ReasoningPassthrough#NONE} when it was not set. */
    public ReasoningPassthrough getReasoningPassthrough() {
        return reasoningPassthrough == null ? ReasoningPassthrough.NONE : reasoningPassthrough;
    }

    /** Sets the value of {@link #getReasoningPassthrough()}. */
    public void setReasoningPassthrough(ReasoningPassthrough reasoningPassthrough) {
        this.reasoningPassthrough = reasoningPassthrough == ReasoningPassthrough.NONE ? null : reasoningPassthrough;
    }

    /**
     * As {@link #getReasoningPassthrough()} says: never for {@code NONE}; for {@code TOOL_CALLS} only for the calls the model made
     * in the turn that is going on (the tool calls go on with the thoughts that made them, a later turn starts without them, as the
     * documentation of Gemma 4 asks); for {@code ALWAYS} for every message that has it.
     */
    @Override
    public boolean sendsReasoning(LLMChatMessage message) {
        if (message.getReasoning() == null) {
            return false;
        }
        return switch (getReasoningPassthrough()) {
            case NONE -> false;
            case TOOL_CALLS -> message.hasToolCalls() && message.isReasoningInTurn();
            case ALWAYS -> true;
        };
    }

    /** How the tokens are counted, {@code null} for automatic (the server's tokenizer endpoints, then a local estimate). */
    public String getTokenizer() {
        return tokenizer;
    }

    /** Sets how the tokens are counted. */
    public void setTokenizer(String tokenizer) {
        this.tokenizer = tokenizer;
    }
}
