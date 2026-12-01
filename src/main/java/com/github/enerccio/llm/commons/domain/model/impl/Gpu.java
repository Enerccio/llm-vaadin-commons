package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.model.converter.EncryptedStringConverter;
import jakarta.persistence.*;

/**
 * A GPU (or any machine that holds one model at a time) shared by the AIs and the extensions of the installation. Set up by the
 * administrator; what is loaded on it is known only while the application runs (see {@code GpuService}).
 */
@Entity
@Table(name = "gpus")
public class Gpu extends BaseEntity {

    @Column(nullable = false)
    private String name = "";

    /** Programs or people outside this application use it too: what is loaded is never known, the acquire steps run before every job. */
    @Column(name = "used_outside", nullable = false)
    private boolean usedOutside;

    /**
     * The card arbiter (gpu-control's {@code /gpu/lease}) that programs sharing the card take turns through; blank for none. With one, a
     * switch takes the card's lease and {@link #usedOutside} is not needed.
     */
    @Column(name = "arbiter_url", length = 2000)
    private String arbiterUrl;

    /** The token of the card arbiter ({@code GPU_CONTROL_TOKEN}), stored encrypted. */
    @Lob
    @Column(name = "arbiter_token")
    @Convert(converter = EncryptedStringConverter.class)
    private String arbiterToken;

    /** The name of the GPU. */
    public String getName() {
        return name;
    }

    /** Sets the name of the GPU. */
    public void setName(String name) {
        this.name = name;
    }

    /** Whether programs or people outside the application use the GPU too: the acquire steps then run before every job. */
    public boolean isUsedOutside() {
        return usedOutside;
    }

    /** Sets whether the GPU is used outside the application. */
    public void setUsedOutside(boolean usedOutside) {
        this.usedOutside = usedOutside;
    }

    /** The address of the card arbiter, blank for none. */
    public String getArbiterUrl() {
        return arbiterUrl;
    }

    /** Sets the address of the card arbiter (blank: none). */
    public void setArbiterUrl(String arbiterUrl) {
        this.arbiterUrl = arbiterUrl;
    }

    /** The token of the card arbiter. */
    public String getArbiterToken() {
        return arbiterToken;
    }

    /** Sets the token of the card arbiter. */
    public void setArbiterToken(String arbiterToken) {
        this.arbiterToken = arbiterToken;
    }

    /** Whether the GPU takes turns through a card arbiter. */
    public boolean hasArbiter() {
        return arbiterUrl != null && !arbiterUrl.isBlank();
    }
}
