package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.OwnedEntity;
import com.github.enerccio.llm.commons.domain.service.job.JobStatus;
import jakarta.persistence.*;

import java.util.Date;

/**
 * A finished unit of work that talked to an external AI (a generation, a speech clip, an image...), logged for the
 * administrator's overview, metadata only: no prompt, no answer, no text. The owner is the user it ran for. A job that is
 * running now is not here but in the {@code JobRegistry}; it is written when it ends, together with its {@link JobCall}s.
 */
@Entity
@Table(name = "jobs")
public class Job extends OwnedEntity {

    /**
     * The login of the owner when the job ran; stays readable if the user is renamed or purged.
     */
    @Column(length = 255)
    private String ownerLogin;

    @Column(nullable = false, length = 64)
    private String kind;

    @Column(length = 255)
    private String label;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private JobStatus status;

    @Temporal(TemporalType.TIMESTAMP)
    @Column(nullable = false)
    private Date startedAt;

    @Temporal(TemporalType.TIMESTAMP)
    private Date endedAt;

    @Column(nullable = false)
    private int callCount;

    @Column(nullable = false)
    private int failedCalls;

    /** The login of the owner when the job ran; stays readable after the user is renamed or purged. */
    public String getOwnerLogin() {
        return ownerLogin;
    }

    /** Sets the login of the owner when the job ran. */
    public void setOwnerLogin(String ownerLogin) {
        this.ownerLogin = ownerLogin;
    }

    /** The kind of the job (what kind of work it was), for the filters of the overview. */
    public String getKind() {
        return kind;
    }

    /** Sets the kind of the job. */
    public void setKind(String kind) {
        this.kind = kind;
    }

    /** The text the overview shows for the job. */
    public String getLabel() {
        return label;
    }

    /** Sets the text the overview shows for the job. */
    public void setLabel(String label) {
        this.label = label;
    }

    /** How the job ended. */
    public JobStatus getStatus() {
        return status;
    }

    /** Sets how the job ended. */
    public void setStatus(JobStatus status) {
        this.status = status;
    }

    /** When the job started. */
    public Date getStartedAt() {
        return startedAt;
    }

    /** Sets when the job started. */
    public void setStartedAt(Date startedAt) {
        this.startedAt = startedAt;
    }

    /** When the job ended. */
    public Date getEndedAt() {
        return endedAt;
    }

    /** Sets when the job ended. */
    public void setEndedAt(Date endedAt) {
        this.endedAt = endedAt;
    }

    /** How many calls the job made. */
    public int getCallCount() {
        return callCount;
    }

    /** Sets how many calls the job made. */
    public void setCallCount(int callCount) {
        this.callCount = callCount;
    }

    /** How many of its calls failed. */
    public int getFailedCalls() {
        return failedCalls;
    }

    /** Sets how many of its calls failed. */
    public void setFailedCalls(int failedCalls) {
        this.failedCalls = failedCalls;
    }
}
