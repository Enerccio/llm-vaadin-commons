package com.github.enerccio.llm.commons.domain.security.model;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import jakarta.persistence.*;

/**
 * Whether a user has a {@link PermissionType}: one per user and type, the user without one does not have the
 * permission. The {@link #getOwner() owner} is only the administrator who gave it, it does not matter for the check -
 * {@code PermissionService} finds the permission of the holder whoever created it.
 */
@Entity
@Table(name = "permissions")
public class Permission extends ExtendableEntity {

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 64)
    private PermissionType permissionType;

    // nullable: the cleanup nulls the reference before it purges the user
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "holder_id")
    @CleanupReference(Policy.OWNED_BY)
    private User permissionHolder;

    @Column(nullable = false)
    private boolean granted;

    // settings of single permission types, extended attributes: no column is needed, the permissions are always read
    // by their holder

    /**
     * {@link PermissionType#HELPER}: for a shared help AI, whether the limits of the user and their usage apply to the
     * questions as to any other request to the AI. Without it, or for an AI that is not shared, the owner of the AI
     * pays: the questions are not limited and not counted for the user.
     */
    @Transient
    @ExtendedAttribute
    private Boolean helperApplyLimits = false;

    /**
     * {@link PermissionType#HELPER}: whether the help assistant may move through the interface for the user (open a
     * section, select a tab). Only moves that are harmless and can be undone.
     */
    @Transient
    @ExtendedAttribute
    private Boolean helperInteractions = false;

    /**
     * {@link PermissionType#AGENTS}: how many runs of the user can work at once (running, waiting for an approval,
     * pausing or stopping; a run that waits for the user to write to it is not counted). One when not set.
     */
    @Transient
    @ExtendedAttribute
    private Integer agentsMaxConcurrentRuns;

    /**
     * {@link PermissionType#AGENTS}: most tokens (sent and generated) one run of the user can spend; none or zero is
     * no limit.
     */
    @Transient
    @ExtendedAttribute
    private Long agentsRunTokenBudget;

    /**
     * {@link PermissionType#AGENTS}: how many agents the user can have, the clones of an agent included; five when not
     * set, zero lets the user keep their agents and run them but not create or clone another.
     */
    @Transient
    @ExtendedAttribute
    private Integer agentsMaxAgents;

    /**
     * {@link PermissionType#AGENTS}: how many working copies the agent runs of the user keep at once (a run that is
     * not finished keeps its copy, a paused one too); none or zero is no limit besides the number of agents.
     */
    @Transient
    @ExtendedAttribute
    private Integer agentsMaxCopies;

    /**
     * {@link PermissionType#AGENTS}: the largest file an agent of the user can write to its workspace, in KB; the
     * default of the application when not set.
     */
    @Transient
    @ExtendedAttribute
    private Integer agentsMaxFileKb;

    /**
     * {@link PermissionType#AGENTS}: how much all the files in the workspace of one agent of the user can take, in MB;
     * the default of the application when not set.
     */
    @Transient
    @ExtendedAttribute
    private Integer agentsMaxWorkspaceMb;

    /**
     * {@link PermissionType#AGENTS}: how many files the workspace of one agent of the user can hold; the default of the
     * application when not set.
     */
    @Transient
    @ExtendedAttribute
    private Integer agentsMaxWorkspaceFiles;

    /**
     * {@link PermissionType#AGENTS}: the most the checkpoints of one run take on the disk, in MB; empty is the default of the application.
     */
    @Transient
    @ExtendedAttribute
    private Integer agentsMaxCheckpointMb;

    /**
     * {@link PermissionType#AGENTS}: how many requests to the model one run of the user can have in the air at once, the
     * agent and its sub-agents together. One when not set: the agent waits (parked) while its only sub-agent asks the model.
     */
    @Transient
    @ExtendedAttribute
    private Integer agentsMaxConcurrency;

    /**
     * {@link PermissionType#NOTIFICATIONS}: whether the messages may go to addresses on the machine of the server and
     * in the private networks it can reach (localhost, 192.168.x.x, 10.x.x.x, link-local ones). Off: only public
     * addresses are called. It counts only while the permission is granted.
     */
    @Transient
    @ExtendedAttribute
    private Boolean notificationsAllowLocal = false;

    /**
     * {@link PermissionType#VERSION_HISTORY}: the most versions of a text the history of the user's objects keeps; the ceiling
     * the administrator sets, none is no limit from this level (the objects, folders and user settings may still limit). The
     * application default ({@code EffectiveHistoryLimit#DEFAULT_MAX_VERSIONS}) when the user has no permission at all.
     */
    @Transient
    @ExtendedAttribute
    private Integer historyMaxVersions;

    /** What the permission allows. */
    public PermissionType getPermissionType() {
        return permissionType;
    }

    /** Sets what the permission allows. */
    public void setPermissionType(PermissionType permissionType) {
        this.permissionType = permissionType;
    }

    /** The user the permission is for. */
    public User getPermissionHolder() {
        return permissionHolder;
    }

    /** Sets the user the permission is for. */
    public void setPermissionHolder(User permissionHolder) {
        this.permissionHolder = permissionHolder;
    }

    /** Whether the permission is granted. */
    public boolean isGranted() {
        return granted;
    }

    /** Sets whether the permission is granted. */
    public void setGranted(boolean granted) {
        this.granted = granted;
    }

    /** For {@link PermissionType#HELPER}: whether the limits of the user and their usage apply to help questions on a shared help AI. */
    public boolean getHelperApplyLimits() {
        return helperApplyLimits != null && helperApplyLimits;
    }

    /** Sets whether the limits of the user apply to help questions. */
    public void setHelperApplyLimits(boolean helperApplyLimits) {
        this.helperApplyLimits = helperApplyLimits;
    }

    /**
     * For {@link PermissionType#HELPER}: whether the help assistant may move through the interface for the user (harmless moves that can be
     * undone).
     */
    public boolean getHelperInteractions() {
        return helperInteractions != null && helperInteractions;
    }

    /** Sets whether the help assistant may move through the interface for the user. */
    public void setHelperInteractions(boolean helperInteractions) {
        this.helperInteractions = helperInteractions;
    }

    /** For {@link PermissionType#AGENTS}: how many runs of the user can work at once, one when not set. */
    public Integer getAgentsMaxConcurrentRuns() {
        return agentsMaxConcurrentRuns;
    }

    /** Sets how many agent runs of the user can work at once. */
    public void setAgentsMaxConcurrentRuns(Integer agentsMaxConcurrentRuns) {
        this.agentsMaxConcurrentRuns = agentsMaxConcurrentRuns;
    }

    /**
     * For {@link PermissionType#AGENTS}: how many agents the user can have (clones included), five when not set; zero allows no new ones.
     */
    public Integer getAgentsMaxAgents() {
        return agentsMaxAgents;
    }

    /** Sets how many agents the user can have. */
    public void setAgentsMaxAgents(Integer agentsMaxAgents) {
        this.agentsMaxAgents = agentsMaxAgents;
    }

    /**
     * For {@link PermissionType#AGENTS}: how many working copies the runs of the user keep at once; none or zero is no limit besides the
     * number of agents.
     */
    public Integer getAgentsMaxCopies() {
        return agentsMaxCopies;
    }

    /** Sets how many working copies the agent runs of the user keep at once. */
    public void setAgentsMaxCopies(Integer agentsMaxCopies) {
        this.agentsMaxCopies = agentsMaxCopies;
    }

    /**
     * For {@link PermissionType#AGENTS}: the largest file an agent can write to its workspace, in KB; the application's default when not
     * set.
     */
    public Integer getAgentsMaxFileKb() {
        return agentsMaxFileKb;
    }

    /** Sets the largest file an agent can write to its workspace, in KB. */
    public void setAgentsMaxFileKb(Integer agentsMaxFileKb) {
        this.agentsMaxFileKb = agentsMaxFileKb;
    }

    /**
     * For {@link PermissionType#AGENTS}: how much the files in the workspace of one agent can take, in MB; the application's default when
     * not set.
     */
    public Integer getAgentsMaxWorkspaceMb() {
        return agentsMaxWorkspaceMb;
    }

    /** Sets how much the files in the workspace of one agent can take, in MB. */
    public void setAgentsMaxWorkspaceMb(Integer agentsMaxWorkspaceMb) {
        this.agentsMaxWorkspaceMb = agentsMaxWorkspaceMb;
    }

    /** For {@link PermissionType#AGENTS}: how many files the workspace of one agent can hold; the application's default when not set. */
    public Integer getAgentsMaxWorkspaceFiles() {
        return agentsMaxWorkspaceFiles;
    }

    /** Sets how many files the workspace of one agent can hold. */
    public void setAgentsMaxWorkspaceFiles(Integer agentsMaxWorkspaceFiles) {
        this.agentsMaxWorkspaceFiles = agentsMaxWorkspaceFiles;
    }

    /**
     * For {@link PermissionType#AGENTS}: the most the checkpoints of one run take on the disk, in MB; the application's default when not
     * set.
     */
    public Integer getAgentsMaxCheckpointMb() {
        return agentsMaxCheckpointMb;
    }

    /** Sets the most the checkpoints of one run take on the disk, in MB. */
    public void setAgentsMaxCheckpointMb(Integer agentsMaxCheckpointMb) {
        this.agentsMaxCheckpointMb = agentsMaxCheckpointMb;
    }

    /** For {@link PermissionType#AGENTS}: how many requests one run (with its sub-agents) can have in the air at once, one when not set. */
    public Integer getAgentsMaxConcurrency() {
        return agentsMaxConcurrency;
    }

    /** Sets how many requests one agent run can have in the air at once. */
    public void setAgentsMaxConcurrency(Integer agentsMaxConcurrency) {
        this.agentsMaxConcurrency = agentsMaxConcurrency;
    }

    /** For {@link PermissionType#NOTIFICATIONS}: whether messages may go to addresses on the server's machine and its private networks. */
    public boolean getNotificationsAllowLocal() {
        return notificationsAllowLocal != null && notificationsAllowLocal;
    }

    /** Sets whether notification messages may go to local and private addresses. */
    public void setNotificationsAllowLocal(boolean notificationsAllowLocal) {
        this.notificationsAllowLocal = notificationsAllowLocal;
    }

    /**
     * For {@link PermissionType#VERSION_HISTORY}: the most versions of a text the history of the user's objects keeps, {@code null} for no
     * limit from this level.
     */
    public Integer getHistoryMaxVersions() {
        return historyMaxVersions;
    }

    /** Sets the most versions of a text the history of the user's objects keeps. */
    public void setHistoryMaxVersions(Integer historyMaxVersions) {
        this.historyMaxVersions = historyMaxVersions;
    }

    /** For {@link PermissionType#AGENTS}: the most tokens (sent and generated) one run can spend; none or zero is no limit. */
    public Long getAgentsRunTokenBudget() {
        return agentsRunTokenBudget;
    }

    /** Sets the most tokens one agent run can spend. */
    public void setAgentsRunTokenBudget(Long agentsRunTokenBudget) {
        this.agentsRunTokenBudget = agentsRunTokenBudget;
    }
}
