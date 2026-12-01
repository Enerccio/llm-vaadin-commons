package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.List;

/**
 * One way to use a {@link Gpu}: what its acquire steps leave loaded (the language model, an image workflow, the speech model). An AI or a
 * backend of an extension names the lock it needs by its uuid; every request or job takes the lock for its own length (see
 * {@code GpuService}). The GPU stays loaded with the lock after the job; the release steps run only when a job of another lock of the
 * same GPU comes, before that lock's acquire steps. The always steps run before every job of the lock, whether the GPU holds it or not
 * (before the acquire steps when it does not): for what must be made sure of each time, as another program may have used the GPU.
 */
@Entity
@Table(name = "gpu_locks")
public class GpuLock extends BaseEntity {

    @Column(nullable = false)
    private String name = "";

    @ManyToOne(optional = false, fetch = FetchType.EAGER)
    @JoinColumn(name = "gpu_id", nullable = false)
    @CleanupReference(Policy.OWNED_BY)
    private Gpu gpu;

    /** How many jobs of the lock run at once, 0 for no limit (a server that makes one image at a time: 1). */
    private int maxConcurrent;

    /**
     * On a GPU with a card arbiter: the models of the llama-server routers the card must hold for the lock, separated by commas or lines,
     * with variables ({@code {{model | strip:openai/}}}).
     */
    @Column(name = "card_models", length = 2000)
    private String cardModels;

    /** On a GPU with a card arbiter: the containers (of gpu-control) the card must run for the lock, separated by commas or lines. */
    @Column(name = "card_containers", length = 2000)
    private String cardContainers;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "gpu_lock_acquire_steps",
            joinColumns = @JoinColumn(name = "lock_id"),
            inverseJoinColumns = @JoinColumn(name = "step_id"))
    @OrderColumn(name = "ordinal")
    @CleanupReference(Policy.WEAK)
    private List<GpuStep> acquireSteps = new ArrayList<>();

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "gpu_lock_release_steps",
            joinColumns = @JoinColumn(name = "lock_id"),
            inverseJoinColumns = @JoinColumn(name = "step_id"))
    @OrderColumn(name = "ordinal")
    @CleanupReference(Policy.WEAK)
    private List<GpuStep> releaseSteps = new ArrayList<>();

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "gpu_lock_always_steps",
            joinColumns = @JoinColumn(name = "lock_id"),
            inverseJoinColumns = @JoinColumn(name = "step_id"))
    @OrderColumn(name = "ordinal")
    @CleanupReference(Policy.WEAK)
    private List<GpuStep> alwaysSteps = new ArrayList<>();

    /** The name of the lock. */
    public String getName() {
        return name;
    }

    /** Sets the name of the lock. */
    public void setName(String name) {
        this.name = name;
    }

    /** The GPU the lock is for. */
    public Gpu getGpu() {
        return gpu;
    }

    /** Sets the GPU the lock is for. */
    public void setGpu(Gpu gpu) {
        this.gpu = gpu;
    }

    /** How many jobs of the lock run at once, 0 for no limit. */
    public int getMaxConcurrent() {
        return maxConcurrent;
    }

    /** Sets how many jobs of the lock run at once; a negative number is 0. */
    public void setMaxConcurrent(int maxConcurrent) {
        this.maxConcurrent = Math.max(0, maxConcurrent);
    }

    /** The steps that load what the lock needs on the GPU. */
    public List<GpuStep> getAcquireSteps() {
        return acquireSteps;
    }

    /** Sets the steps that load what the lock needs on the GPU; {@code null} is none. */
    public void setAcquireSteps(List<GpuStep> acquireSteps) {
        this.acquireSteps = acquireSteps == null ? new ArrayList<>() : acquireSteps;
    }

    /** The steps that free the GPU for another lock. */
    public List<GpuStep> getReleaseSteps() {
        return releaseSteps;
    }

    /** Sets the steps that free the GPU for another lock; {@code null} is none. */
    public void setReleaseSteps(List<GpuStep> releaseSteps) {
        this.releaseSteps = releaseSteps == null ? new ArrayList<>() : releaseSteps;
    }

    /** The steps that run before every job of the lock, whether the GPU holds it or not. */
    public List<GpuStep> getAlwaysSteps() {
        return alwaysSteps;
    }

    /** Sets the steps that run before every job of the lock; {@code null} is none. */
    public void setAlwaysSteps(List<GpuStep> alwaysSteps) {
        this.alwaysSteps = alwaysSteps == null ? new ArrayList<>() : alwaysSteps;
    }

    /** The models the card must hold for the lock (GPU with a card arbiter), separated by commas or lines. */
    public String getCardModels() {
        return cardModels;
    }

    /** Sets the models the card must hold for the lock. */
    public void setCardModels(String cardModels) {
        this.cardModels = cardModels;
    }

    /** The containers the card must run for the lock (GPU with a card arbiter), separated by commas or lines. */
    public String getCardContainers() {
        return cardContainers;
    }

    /** Sets the containers the card must run for the lock. */
    public void setCardContainers(String cardContainers) {
        this.cardContainers = cardContainers;
    }
}
