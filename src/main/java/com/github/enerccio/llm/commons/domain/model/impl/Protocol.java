package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.collections.ProtocolType;
import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import jakarta.persistence.*;

/**
 * How a request is made from a prompt: the context and reply budget in tokens and the sampling parameters (each with a switch that says
 * whether it is sent).
 */
@Entity
@Inheritance(strategy = InheritanceType.JOINED)
@Table(name = "protocols")
public abstract class Protocol extends ExtendableEntity {

    @Lob
    private String name;

    @Enumerated(value = EnumType.ORDINAL)
    private ProtocolType protocolType;

    // other users see the protocol in "Import from other user" and can import a copy of it
    private boolean shared = false;

    private Integer maxTokens;
    private Integer replyTokens;

    @Transient
    @ExtendedAttribute
    private Boolean temperatureEnabled;

    @Transient
    @ExtendedAttribute
    private Double temperature;

    @Transient
    @ExtendedAttribute
    private Boolean topPEnabled;

    @Transient
    @ExtendedAttribute
    private Double topP;

    @Transient
    @ExtendedAttribute
    private Boolean frequencyPenaltyEnabled;

    @Transient
    @ExtendedAttribute
    private Double frequencyPenalty;

    @Transient
    @ExtendedAttribute
    private Boolean presencePenaltyEnabled;

    @Transient
    @ExtendedAttribute
    private Double presencePenalty;

    /** The name of the protocol. */
    public String getName() {
        return name;
    }

    /** Sets the name of the protocol. */
    public void setName(String name) {
        this.name = name;
    }

    /** Whether other users can see the protocol and import a copy of it. */
    public boolean isShared() {
        return shared;
    }

    /** Sets whether other users can see the protocol and import a copy of it. */
    public void setShared(boolean shared) {
        this.shared = shared;
    }

    /** The most tokens of the context the prompt may fill. */
    public Integer getMaxTokens() {
        return maxTokens;
    }

    /** Sets the most tokens of the context the prompt may fill. */
    public void setMaxTokens(Integer maxTokens) {
        this.maxTokens = maxTokens;
    }

    /** The most tokens the answer may have. */
    public Integer getReplyTokens() {
        return replyTokens;
    }

    /** Sets the most tokens the answer may have. */
    public void setReplyTokens(Integer replyTokens) {
        this.replyTokens = replyTokens;
    }

    /** The kind of the protocol. */
    public ProtocolType getProtocolType() {
        return protocolType;
    }

    /** Sets the kind of the protocol. */
    public void setProtocolType(ProtocolType protocolType) {
        this.protocolType = protocolType;
    }

    /** The temperature, sent when {@link #getTemperatureEnabled()} is on. */
    public Double getTemperature() {
        return temperature;
    }

    /** Sets the temperature. */
    public void setTemperature(Double temperature) {
        this.temperature = temperature;
    }

    /** The top P, sent when {@link #getTopPEnabled()} is on. */
    public Double getTopP() {
        return topP;
    }

    /** Sets the top P. */
    public void setTopP(Double topP) {
        this.topP = topP;
    }

    /** The frequency penalty, sent when {@link #getFrequencyPenaltyEnabled()} is on. */
    public Double getFrequencyPenalty() {
        return frequencyPenalty;
    }

    /** Sets the frequency penalty. */
    public void setFrequencyPenalty(Double frequencyPenalty) {
        this.frequencyPenalty = frequencyPenalty;
    }

    /** The presence penalty, sent when {@link #getPresencePenaltyEnabled()} is on. */
    public Double getPresencePenalty() {
        return presencePenalty;
    }

    /** Sets the presence penalty. */
    public void setPresencePenalty(Double presencePenalty) {
        this.presencePenalty = presencePenalty;
    }

    /** Whether the temperature is sent; off when never set. */
    public Boolean getTemperatureEnabled() {
        return temperatureEnabled == null ? Boolean.FALSE : temperatureEnabled;
    }

    /** Sets whether the temperature is sent. */
    public void setTemperatureEnabled(Boolean temperatureEnabled) {
        this.temperatureEnabled = temperatureEnabled;
    }

    /** Whether the top P is sent; off when never set. */
    public Boolean getTopPEnabled() {
        return topPEnabled == null ? Boolean.FALSE : topPEnabled;
    }

    /** Sets whether the top P is sent. */
    public void setTopPEnabled(Boolean topPEnabled) {
        this.topPEnabled = topPEnabled;
    }

    /** Whether the frequency penalty is sent; off when never set. */
    public Boolean getFrequencyPenaltyEnabled() {
        return frequencyPenaltyEnabled == null ? Boolean.FALSE : frequencyPenaltyEnabled;
    }

    /** Sets whether the frequency penalty is sent. */
    public void setFrequencyPenaltyEnabled(Boolean frequencyPenaltyEnabled) {
        this.frequencyPenaltyEnabled = frequencyPenaltyEnabled;
    }

    /** Whether the presence penalty is sent; off when never set. */
    public Boolean getPresencePenaltyEnabled() {
        return presencePenaltyEnabled == null ? Boolean.FALSE : presencePenaltyEnabled;
    }

    /** Sets whether the presence penalty is sent. */
    public void setPresencePenaltyEnabled(Boolean presencePenaltyEnabled) {
        this.presencePenaltyEnabled = presencePenaltyEnabled;
    }
}
