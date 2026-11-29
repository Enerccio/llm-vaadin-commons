package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.BaseEntity;
import com.github.enerccio.llm.commons.domain.service.job.JobCallType;
import com.github.enerccio.llm.commons.domain.service.job.JobStatus;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import jakarta.persistence.*;

import java.util.Date;

/**
 * One call of a {@link Job} to an external backend: a request to a model, to a speech or an image server. Metadata only.
 */
@Entity
@Table(name = "job_calls")
public class JobCall extends BaseEntity {

    @ManyToOne(optional = false)
    @JoinColumn(name = "job_id", nullable = false)
    @CleanupReference(Policy.OWNED_BY)
    private Job job;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private JobCallType callType;

    /**
     * What was called: the name of the AI, or the host of a speech or image server (never the path or the query).
     */
    @Column(length = 255)
    private String backend;

    @Column(length = 255)
    private String model;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private JobStatus status;

    @Temporal(TemporalType.TIMESTAMP)
    @Column(nullable = false)
    private Date startedAt;

    @Temporal(TemporalType.TIMESTAMP)
    private Date endedAt;

    @Column(length = 1000)
    private String error;

    /** The job the call belongs to. */
    public Job getJob() {
        return job;
    }

    /** Sets the job the call belongs to. */
    public void setJob(Job job) {
        this.job = job;
    }

    /** What kind of service was called. */
    public JobCallType getCallType() {
        return callType;
    }

    /** Sets what kind of service was called. */
    public void setCallType(JobCallType callType) {
        this.callType = callType;
    }

    /** What was called: the name of the AI, or the host of a server (never the path or the query). */
    public String getBackend() {
        return backend;
    }

    /** Sets what was called. */
    public void setBackend(String backend) {
        this.backend = backend;
    }

    /** The model that answered, {@code null} when not known. */
    public String getModel() {
        return model;
    }

    /** Sets the model that answered. */
    public void setModel(String model) {
        this.model = model;
    }

    /** How the call ended. */
    public JobStatus getStatus() {
        return status;
    }

    /** Sets how the call ended. */
    public void setStatus(JobStatus status) {
        this.status = status;
    }

    /** When the call started. */
    public Date getStartedAt() {
        return startedAt;
    }

    /** Sets when the call started. */
    public void setStartedAt(Date startedAt) {
        this.startedAt = startedAt;
    }

    /** When the call ended. */
    public Date getEndedAt() {
        return endedAt;
    }

    /** Sets when the call ended. */
    public void setEndedAt(Date endedAt) {
        this.endedAt = endedAt;
    }

    /** Why the call failed, {@code null} when it did not. */
    public String getError() {
        return error;
    }

    /** Sets why the call failed. */
    public void setError(String error) {
        this.error = error;
    }
}
