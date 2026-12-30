package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.collections.AIType;
import com.github.enerccio.llm.commons.domain.collections.PromptPlacement;
import com.github.enerccio.llm.commons.domain.collections.ReasoningEffort;
import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.service.InferenceService;
import com.github.enerccio.llm.commons.domain.service.inference.LLMChatMessage;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import jakarta.persistence.*;

/**
 * A model the application sends requests to: its provider (the subclass, see {@link AIType}), the limits of the completion and the context,
 * reasoning, the images, the functions, sharing with the other users and their limits, the connections and the GPU lock.
 */
@Entity
@Table(name = "ais")
@Inheritance(strategy = InheritanceType.JOINED)
public class AI extends ExtendableEntity {

    @Enumerated(EnumType.ORDINAL)
    @Column(name = "ai_type")
    private AIType aiType;

    @Transient
    private InferenceService inferenceService;

    @Lob
    private String name;

    @Lob
    private String jailbreak;

    @Column
    private Boolean needsJailbreak;

    // reasoning

    @Column
    private Boolean enabledReasoning;

    @Column
    @Enumerated(EnumType.STRING)
    private ReasoningEffort reasoningEffort;

    @Column
    private Integer maxCompletionTokens;

    @Column
    private Integer maxContext;

    /**
     * Shared with all users: they can pick it for their work, only the owner (an administrator) can see and change
     * it. Real column because the lookups of the user's AIs filter on it.
     */
    @Column(nullable = false)
    private boolean shared = false;

    /**
     * Limits of the users of a shared AI: a JSON object with the settings of each user under their uuid, see
     * {@code AILimits}. Not a column, nothing searches by it; what a user used is in their {@link Usage} (counters
     * that change with every request must not be saved with the AI).
     */
    @Transient
    @ExtendedAttribute
    private String limits;

    /**
     * The connections of this AI: how many requests may be on the way to it at once, every request of every user and every kind
     * (the generation, a side query, an agent, a plugin); the rest waits in the order it came (see {@code AIGate}). Null (or
     * less than one) is one connection, see {@link #getConnections()}: a local server with one slot (a single GPU) needs no
     * setting, a cloud model that answers several at once sets more.
     */
    @Transient
    @ExtendedAttribute
    private Integer maxConcurrentRequests;

    /**
     * The reasoning effort sent as it is written when {@link #reasoningEffort} is {@link ReasoningEffort#CUSTOM}
     * (an OpenAI-compatible model that takes other values than the listed ones, such as xhigh or off).
     */
    @Transient
    @ExtendedAttribute
    private String customReasoningEffort;

    /** Whether the tokens the model may think are limited to {@link #reasoningTokenBudget}. */
    @Transient
    @ExtendedAttribute
    private Boolean reasoningBudgetEnabled;

    /** The most tokens the model may think in an answer, kept while the limit is off. */
    @Transient
    @ExtendedAttribute
    private Integer reasoningTokenBudget;

    /**
     * Whether the model is multimodal (takes images): the application sends it the images that belong to a request. A
     * model without vision refuses such a request. Off when never set. The field keeps its old name because it is the key of the stored extended attribute.
     */
    @Transient
    @ExtendedAttribute
    private Boolean sendLoreImages;

    /**
     * Whether the model takes images (multimodal): the application then sends it the images that belong to a request. Off when never set.
     */
    public boolean isMultimodal() {
        return Boolean.TRUE.equals(sendLoreImages);
    }

    /** Sets whether the model takes images. */
    public void setMultimodal(boolean multimodal) {
        this.sendLoreImages = multimodal ? Boolean.TRUE : null;
    }

    /**
     * The old setting "images in the system message" ({@code true} is {@link PromptPlacement#SYSTEM}), read when
     * {@link #imagePlacement} was never set; the field keeps its name, the key of the stored extended attribute.
     */
    @Transient
    @ExtendedAttribute
    private Boolean loreImagesInSystem;

    /**
     * Where the images go, used only with {@link #isMultimodal()}: {@link PromptPlacement#SYSTEM} the images of the system prompt into
     * the system message itself (OpenAI-compatible models whose chat template takes images there; the images of the other
     * messages after their text), {@link PromptPlacement#BEFORE} before the text of their message (as Gemma 4 wants it, the
     * images of the system prompt in a message of their own), {@link PromptPlacement#AFTER} after it (the default). Audio and
     * other files always follow the text.
     */
    @Transient
    @ExtendedAttribute
    private PromptPlacement imagePlacement;

    /**
     * Where the definitions of the functions go: {@link PromptPlacement#SYSTEM} only in the {@code tools} of the request (the
     * chat template puts them into the system turn; the default), {@link PromptPlacement#BEFORE} / {@link PromptPlacement#AFTER}
     * written out also at the start / end of the latest user message. The {@code tools} of the request are always sent: the
     * server needs them to recognise the calls.
     */
    @Transient
    @ExtendedAttribute
    private PromptPlacement functionsPlacement;

    /**
     * A rule added to every request that offers functions, such as "you act only through function calls, never write a call
     * as text"; null or blank: none.
     */
    @Transient
    @ExtendedAttribute
    private String functionRule;

    /** Where the {@link #functionRule} goes; {@link PromptPlacement#AFTER} when never set. */
    @Transient
    @ExtendedAttribute
    private PromptPlacement functionRulePlacement;

    /**
     * Whether consecutive messages of the same role (user, user, user) are sent as one message ({@code PromptPlacements#mergeConsecutive}).
     * A block inserted as a user message just before the latest one then becomes the start of it: llama.cpp keeps a checkpoint of the
     * prompt at the start of the last user message, so the text before the block stays cached on models with sliding window
     * attention. Off when never set.
     */
    @Transient
    @ExtendedAttribute
    private Boolean mergeConsecutiveRoles;

    /**
     * Whether consecutive messages of the same role are sent as one message, see {@code PromptPlacements#mergeConsecutive}. Off when never
     * set.
     */
    public boolean isMergeConsecutiveRoles() {
        return Boolean.TRUE.equals(mergeConsecutiveRoles);
    }

    /** Sets whether consecutive messages of the same role are sent as one message. */
    public void setMergeConsecutiveRoles(boolean mergeConsecutiveRoles) {
        this.mergeConsecutiveRoles = mergeConsecutiveRoles ? Boolean.TRUE : null;
    }

    /** Never null: the setting, or the old checkbox ({@link PromptPlacement#SYSTEM} / {@link PromptPlacement#AFTER}). */
    public PromptPlacement getImagePlacement() {
        if (imagePlacement != null) {
            return imagePlacement;
        }
        return Boolean.TRUE.equals(loreImagesInSystem) ? PromptPlacement.SYSTEM : PromptPlacement.AFTER;
    }

    /** Sets the value of {@link #getImagePlacement()}. */
    public void setImagePlacement(PromptPlacement imagePlacement) {
        this.imagePlacement = imagePlacement == PromptPlacement.AFTER ? null : imagePlacement;
        this.loreImagesInSystem = null;
    }

    /** Never null, {@link PromptPlacement#SYSTEM} when it was not set. */
    public PromptPlacement getFunctionsPlacement() {
        return functionsPlacement == null ? PromptPlacement.SYSTEM : functionsPlacement;
    }

    /** Sets the value of {@link #getFunctionsPlacement()}. */
    public void setFunctionsPlacement(PromptPlacement functionsPlacement) {
        this.functionsPlacement = functionsPlacement == PromptPlacement.SYSTEM ? null : functionsPlacement;
    }

    /** The rule added to every request that offers functions ("act only through function calls"), {@code null} for none. */
    public String getFunctionRule() {
        return functionRule;
    }

    /** Sets the rule added to every request that offers functions; blank is none. */
    public void setFunctionRule(String functionRule) {
        this.functionRule = functionRule == null || functionRule.isBlank() ? null : functionRule.strip();
    }

    /** Never null, {@link PromptPlacement#AFTER} when it was not set. */
    public PromptPlacement getFunctionRulePlacement() {
        return functionRulePlacement == null ? PromptPlacement.AFTER : functionRulePlacement;
    }

    /** Sets the value of {@link #getFunctionRulePlacement()}. */
    public void setFunctionRulePlacement(PromptPlacement functionRulePlacement) {
        this.functionRulePlacement = functionRulePlacement == PromptPlacement.AFTER ? null : functionRulePlacement;
    }

    /**
     * The uuid of the {@link GpuLock} every request to this AI takes (see {@code GpuService}): the model runs on a GPU shared with other
     * AIs or extensions. Null: no lock.
     */
    @Transient
    @ExtendedAttribute
    private String gpuLock;

    /** The uuid of the {@link GpuLock} every request to this AI takes, {@code null} for none. */
    public String getGpuLock() {
        return gpuLock;
    }

    /** Sets the uuid of the GPU lock of the AI; blank is none. */
    public void setGpuLock(String gpuLock) {
        this.gpuLock = gpuLock == null || gpuLock.isBlank() ? null : gpuLock;
    }

    /** The number as it is stored, null when it was never set; {@link #getConnections()} is what applies. */
    public Integer getMaxConcurrentRequests() {
        return maxConcurrentRequests;
    }

    /** The connections that apply: the setting, one when there is none. */
    public int getConnections() {
        return maxConcurrentRequests == null || maxConcurrentRequests < 1 ? 1 : maxConcurrentRequests;
    }

    /** Sets the value of {@link #getMaxConcurrentRequests()}. */
    public void setMaxConcurrentRequests(Integer maxConcurrentRequests) {
        this.maxConcurrentRequests = maxConcurrentRequests;
    }

    /** The kind of the AI, see {@link AIType}. */
    public AIType getAiType() {
        return aiType;
    }

    /** Sets the kind of the AI; forgets the cached inference service. */
    public void setAiType(AIType aiType) {
        this.aiType = aiType;
        this.inferenceService = null;
    }

    /** The inference service of the AI, cached (not stored); {@code null} until it is resolved. */
    public InferenceService getInferenceService() {
        return inferenceService;
    }

    /** Caches the inference service of the AI. */
    public void setInferenceService(InferenceService inferenceService) {
        this.inferenceService = inferenceService;
    }

    /** The name of the AI, shown to the users. */
    public String getName() {
        return name;
    }

    /** Sets the name of the AI. */
    public void setName(String name) {
        this.name = name;
    }

    /** The text sent to unlock answers the model would refuse, used when {@link #getNeedsJailbreak()} is on. */
    public String getJailbreak() {
        return jailbreak;
    }

    /** Sets the text sent to unlock answers the model would refuse. */
    public void setJailbreak(String jailbreak) {
        this.jailbreak = jailbreak;
    }

    /** Whether the requests carry the {@link #getJailbreak() jailbreak}. */
    public Boolean getNeedsJailbreak() {
        return needsJailbreak;
    }

    /** Sets whether the requests carry the jailbreak. */
    public void setNeedsJailbreak(Boolean needsJailbreak) {
        this.needsJailbreak = needsJailbreak;
    }

    /** Whether the model is asked to think (reason) before it answers. */
    public Boolean getEnabledReasoning() {
        return enabledReasoning;
    }

    /** Sets whether the model is asked to think before it answers. */
    public void setEnabledReasoning(Boolean enabledReasoning) {
        this.enabledReasoning = enabledReasoning;
    }

    /** How much the model may think, {@code null} for the provider's default. */
    public ReasoningEffort getReasoningEffort() {
        return reasoningEffort;
    }

    /** Sets how much the model may think. */
    public void setReasoningEffort(ReasoningEffort reasoningEffort) {
        this.reasoningEffort = reasoningEffort;
    }

    /** Whether the thinking of the model is limited, see {@link #getReasoningTokenBudget()}. Off when never set. */
    public boolean isReasoningBudgetEnabled() {
        return Boolean.TRUE.equals(reasoningBudgetEnabled);
    }

    /** Turns the limit of the thinking on or off. */
    public void setReasoningBudgetEnabled(boolean reasoningBudgetEnabled) {
        this.reasoningBudgetEnabled = reasoningBudgetEnabled;
    }

    /**
     * The most tokens the model may think in an answer as it was entered, null when never set. What applies to a request is
     * {@code TokenLimits.reasoningTokens}.
     */
    public Integer getReasoningTokenBudget() {
        return reasoningTokenBudget;
    }

    /** Sets the most tokens the model may think in an answer; it has to be smaller than {@link #getMaxCompletionTokens()}, the answer needs the rest. */
    public void setReasoningTokenBudget(Integer reasoningTokenBudget) {
        this.reasoningTokenBudget = reasoningTokenBudget;
    }

    /** The reasoning effort sent as written with {@link ReasoningEffort#CUSTOM}, {@code null} when none is set. */
    public String getCustomReasoningEffort() {
        return customReasoningEffort;
    }

    /** Sets the reasoning effort sent as written with {@link ReasoningEffort#CUSTOM}; blank clears it. */
    public void setCustomReasoningEffort(String customReasoningEffort) {
        this.customReasoningEffort = customReasoningEffort == null || customReasoningEffort.isBlank() ? null : customReasoningEffort.strip();
    }

    /** The most tokens an answer may have, {@code null} for the provider's default. */
    public Integer getMaxCompletionTokens() {
        return maxCompletionTokens;
    }

    /** Sets the most tokens an answer may have. */
    public void setMaxCompletionTokens(Integer maxCompletionTokens) {
        this.maxCompletionTokens = maxCompletionTokens;
    }

    /** The context size of the model in tokens, {@code null} when not known. */
    public Integer getMaxContext() {
        return maxContext;
    }

    /** Sets the context size of the model in tokens. */
    public void setMaxContext(Integer maxContext) {
        this.maxContext = maxContext;
    }

    /**
     * Whether the thinking of the message ({@link LLMChatMessage#getReasoning()}) is sent back to the model with it, so it takes room in
     * the context: whoever estimates the tokens of a request counts it then. Never, unless the kind of AI sends it.
     */
    public boolean sendsReasoning(LLMChatMessage message) {
        return false;
    }

    /** Whether the AI is shared with all users: they can pick it for their work, only its owner (an administrator) sees and changes it. */
    public boolean isShared() {
        return shared;
    }

    /** Sets whether the AI is shared with all users. */
    public void setShared(boolean shared) {
        this.shared = shared;
    }

    /** The limits of the users of a shared AI as stored (JSON keyed by user uuid), read through {@code AILimits}. */
    public String getLimits() {
        return limits;
    }

    /** Sets the stored limits of the users of a shared AI. */
    public void setLimits(String limits) {
        this.limits = limits;
    }
}
