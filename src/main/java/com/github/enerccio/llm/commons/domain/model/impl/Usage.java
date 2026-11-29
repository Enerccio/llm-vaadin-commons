package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.OwnedEntity;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import jakarta.persistence.*;

import java.util.Date;

/**
 * What a user has used of an AI. There is one per AI and user (the owner of this entity): an AI that is used by its
 * owner only has one, a shared AI has one for everybody who uses it. Counts what the user used, and since the last reset for their limit ({@code AILimit}).
 * <p>
 * Counters are real columns because they are added up in SQL ({@code UsageRepository#add}), not read and saved, so
 * parallel generations don't lose counts.
 */
@Entity
@Table(name = "usages")
public class Usage extends OwnedEntity {

    // nullable: the cleanup nulls the reference before it purges the AI
    @ManyToOne
    @JoinColumn(name = "ai_id")
    @CleanupReference(Policy.OWNED_BY)
    private AI ai;

    /**
     * Tokens sent to the model (the prompt).
     */
    @Column(nullable = false)
    private long prefillTokens;

    /**
     * Tokens the model generated (the response, reasoning included).
     */
    @Column(nullable = false)
    private long generatedTokens;

    /**
     * Number of requests the counters were added up from.
     */
    @Column(nullable = false)
    private long requests;

    /**
     * Tokens sent since the last reset of the user's token limit ({@code AILimit}); only counted while the user has
     * one, zero otherwise. Stale when {@link #lastUsed} is before the start of the current period, see
     * {@code AILimitService#getStatus}.
     */
    @Column(nullable = false)
    private long periodPrefillTokens;

    /**
     * Tokens generated since the last reset, see {@link #periodPrefillTokens}.
     */
    @Column(nullable = false)
    private long periodGeneratedTokens;

    @Temporal(TemporalType.TIMESTAMP)
    private Date lastUsed;

    /** The AI the usage is of; {@code null} after the cleanup purged it. */
    public AI getAi() {
        return ai;
    }

    /** Sets the AI the usage is of. */
    public void setAi(AI ai) {
        this.ai = ai;
    }

    /** The tokens sent to the model. */
    public long getPrefillTokens() {
        return prefillTokens;
    }

    /** Sets the tokens sent to the model. */
    public void setPrefillTokens(long prefillTokens) {
        this.prefillTokens = prefillTokens;
    }

    /** The tokens the model generated, reasoning included. */
    public long getGeneratedTokens() {
        return generatedTokens;
    }

    /** Sets the tokens the model generated. */
    public void setGeneratedTokens(long generatedTokens) {
        this.generatedTokens = generatedTokens;
    }

    /** How many requests the counters were added up from. */
    public long getRequests() {
        return requests;
    }

    /** Sets how many requests the counters were added up from. */
    public void setRequests(long requests) {
        this.requests = requests;
    }

    /** The tokens sent since the last reset of the user's limit; stale when {@link #getLastUsed()} is before the current period. */
    public long getPeriodPrefillTokens() {
        return periodPrefillTokens;
    }

    /** Sets the tokens sent since the last reset. */
    public void setPeriodPrefillTokens(long periodPrefillTokens) {
        this.periodPrefillTokens = periodPrefillTokens;
    }

    /** The tokens generated since the last reset of the user's limit. */
    public long getPeriodGeneratedTokens() {
        return periodGeneratedTokens;
    }

    /** Sets the tokens generated since the last reset. */
    public void setPeriodGeneratedTokens(long periodGeneratedTokens) {
        this.periodGeneratedTokens = periodGeneratedTokens;
    }

    /** When the AI was last used. */
    public Date getLastUsed() {
        return lastUsed;
    }

    /** Sets when the AI was last used. */
    public void setLastUsed(Date lastUsed) {
        this.lastUsed = lastUsed;
    }
}
