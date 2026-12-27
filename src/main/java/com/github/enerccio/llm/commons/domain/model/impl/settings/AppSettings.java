package com.github.enerccio.llm.commons.domain.model.impl.settings;

import com.github.enerccio.llm.commons.domain.model.Setting;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import com.google.gson.JsonObject;
import jakarta.persistence.*;

import java.util.Date;

/**
 * The settings of the installation, one row: the versions of the data, the scheduled backups, the help assistant, the agents and the
 * writing statistics.
 */
@Entity
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorValue("AppSettings")
public class AppSettings extends Setting {

    @Transient
    @ExtendedAttribute
    private Integer dbVersion = 1;

    @Transient
    @ExtendedAttribute
    private Integer appVersion = 1;

    // scheduled database backups

    @Transient
    @ExtendedAttribute
    private Boolean backupScheduleEnabled = false;

    /**
     * Cron expression, 5 fields (minute hour day-of-month month day-of-week), 6 fields with seconds or a macro
     * like {@code @daily}.
     */
    @Transient
    @ExtendedAttribute
    private String backupSchedule = "0 3 * * *";

    /**
     * Number of scheduled backups kept, older ones are deleted. 0 keeps all.
     */
    @Transient
    @ExtendedAttribute
    private Integer backupKeep = 7;

    @Transient
    @ExtendedAttribute
    private Date lastScheduledBackup;

    /**
     * When the schedule was last changed - scheduled runs missed before this time are not caught up.
     */
    @Transient
    @ExtendedAttribute
    private Date backupScheduleChanged;

    // AIs

    /**
     * Whether users who are not administrators can create their own AIs. Replaced by the permission
     * {@code PermissionType.CREATE_AI}; only {@code PermissionsMigration} reads it, to give the permission to the users
     * of an installation that had it on. Null (never set) means allowed.
     *
     * @deprecated no longer used by the application
     */
    @Deprecated
    @Transient
    @ExtendedAttribute
    private Boolean userAisAllowed = true;

    // help assistant

    /**
     * Whether the help assistant (a chat about the manual) is on for everybody. Replaced by the permission
     * {@code PermissionType.HELPER}; only {@code PermissionsMigration} reads it. Off by default.
     *
     * @deprecated no longer used by the application
     */
    @Deprecated
    @Transient
    @ExtendedAttribute
    private Boolean helpEnabled = false;

    /**
     * Uuid of the AI the help assistant uses, an AI of an administrator (shared or not).
     */
    @Transient
    @ExtendedAttribute
    private String helpAiUuid;

    /**
     * For a shared help AI: whether the limits of the user and their usage apply to the help questions as to any
     * other request to the AI. Without it, or for an AI that is not shared, the help is paid by the owner of the AI,
     * not limited and not counted for the user. Replaced by {@code Permission.helperApplyLimits} of the permission
     * {@code HELPER}; only {@code PermissionsMigration} reads it.
     *
     * @deprecated no longer used by the application
     */
    @Deprecated
    @Transient
    @ExtendedAttribute
    private Boolean helpApplyLimits = false;

    /**
     * Whether the help assistant may move through the interface for the user (open a section, select a tab). Only
     * moves that are harmless and can be undone; off by default. Replaced by {@code Permission.helperInteractions} of
     * the permission {@code HELPER}; only {@code PermissionsMigration} reads it.
     *
     * @deprecated no longer used by the application
     */
    @Deprecated
    @Transient
    @ExtendedAttribute
    private Boolean helpInteractions = false;

    /**
     * Whether the help assistant may read the data of the Admin page (the state of the extensions, their logs, the
     * backups, the cleanup, counts of users) for an administrator who asks it: it all goes to the AI of the assistant,
     * which may be an external provider. Off by default.
     */
    @Transient
    @ExtendedAttribute
    private Boolean helpAdminData = false;

    /**
     * The instructions of the help assistant for administrators, null or empty for the default
     * ({@code HelpPrompts.ADMIN}).
     */
    @Transient
    @ExtendedAttribute
    private String helpPromptAdmin;

    /**
     * The instructions of the help assistant for the other users, null or empty for the default
     * ({@code HelpPrompts.USER}).
     */
    @Transient
    @ExtendedAttribute
    private String helpPromptUser;

    // agents

    /**
     * Whether the application may not send messages to the webhooks of users about their agents; null (the default) is it may. An
     * administrator turns it off where a URL typed by a user must not be called from the server.
     */
    @Transient
    @ExtendedAttribute
    private Boolean agentWebhooksDisabled;

    /**
     * The system prompt of the agents that have none of their own and whose user has none in the settings; blank is
     * {@code Defaults.agentPrompt()}.
     */
    @Transient
    @ExtendedAttribute
    private String defaultAgentPrompt;

    /**
     * The compaction prompt of the agents that have none of their own and whose user has none in the settings; blank is
     * {@code Defaults.agentCompactionPrompt()}.
     */
    @Transient
    @ExtendedAttribute
    private String defaultAgentCompactionPrompt;

    // command bundles

    /**
     * The administrator's choices of the command bundles: per bundle id, per command name, whether the command is in the
     * bundle ({@code true}) or out of it ({@code false}); a command not named follows the defaults of the bundle.
     */
    @ExtendedAttribute(inject = true, injectPrefix = "commandBundles")
    @Transient
    private JsonObject commandBundles = new JsonObject();

    // storage locations

    /**
     * The storage locations for external files, by id (name, folder, mode, uuids of the users); read and written by
     * {@code StorageLocationService} only.
     */
    @ExtendedAttribute(inject = true, injectPrefix = "storageLocations")
    @Transient
    private JsonObject storageLocations = new JsonObject();

    // writing statistics

    /**
     * Whether the writing statistics are recorded at all; null (the default) is on. Off stops it for every user, whatever they chose.
     */
    @Transient
    @ExtendedAttribute
    private Boolean statisticsRecording;

    /**
     * How many months of the writing statistics are kept for every user, older days are deleted for good; null or zero keeps everything.
     * A user may choose a shorter time, never a longer one.
     */
    @Transient
    @ExtendedAttribute
    private Integer statisticsKeepMonths;

    /** Whether writing statistics are recorded; on when never set. */
    public boolean isStatisticsRecording() {
        return statisticsRecording == null || statisticsRecording;
    }

    /** Sets whether writing statistics are recorded. */
    public void setStatisticsRecording(Boolean statisticsRecording) {
        this.statisticsRecording = statisticsRecording;
    }

    /** How many months of writing statistics are kept, {@code null} for all. */
    public Integer getStatisticsKeepMonths() {
        return statisticsKeepMonths;
    }

    /** Sets how many months of writing statistics are kept. */
    public void setStatisticsKeepMonths(Integer statisticsKeepMonths) {
        this.statisticsKeepMonths = statisticsKeepMonths;
    }

    /** The version the database data was migrated to, see {@code ApplicationInitializer}. */
    public Integer getDbVersion() {
        return dbVersion;
    }

    /** Sets the version the database data was migrated to. */
    public void setDbVersion(Integer dbVersion) {
        this.dbVersion = dbVersion;
    }

    /** The version the application data was migrated to, see {@code ApplicationInitializer}. */
    public Integer getAppVersion() {
        return appVersion;
    }

    /** Sets the version the application data was migrated to. */
    public void setAppVersion(Integer appVersion) {
        this.appVersion = appVersion;
    }

    /** Whether the database is backed up on a schedule. */
    public Boolean getBackupScheduleEnabled() {
        return backupScheduleEnabled;
    }

    /** Sets whether the database is backed up on a schedule. */
    public void setBackupScheduleEnabled(Boolean backupScheduleEnabled) {
        this.backupScheduleEnabled = backupScheduleEnabled;
    }

    /** The cron expression of the scheduled backups (5 fields, 6 with seconds, or a macro like {@code @daily}). */
    public String getBackupSchedule() {
        return backupSchedule;
    }

    /** Sets the cron expression of the scheduled backups. */
    public void setBackupSchedule(String backupSchedule) {
        this.backupSchedule = backupSchedule;
    }

    /** How many scheduled backups are kept, older ones are deleted; 0 keeps all. */
    public Integer getBackupKeep() {
        return backupKeep;
    }

    /** Sets how many scheduled backups are kept. */
    public void setBackupKeep(Integer backupKeep) {
        this.backupKeep = backupKeep;
    }

    /** When the last scheduled backup was made. */
    public Date getLastScheduledBackup() {
        return lastScheduledBackup;
    }

    /** Sets when the last scheduled backup was made. */
    public void setLastScheduledBackup(Date lastScheduledBackup) {
        this.lastScheduledBackup = lastScheduledBackup;
    }

    /** When the schedule was last changed: runs missed before it are not caught up. */
    public Date getBackupScheduleChanged() {
        return backupScheduleChanged;
    }

    /** Sets when the backup schedule was last changed. */
    public void setBackupScheduleChanged(Date backupScheduleChanged) {
        this.backupScheduleChanged = backupScheduleChanged;
    }

    /**
     * Whether users who are not administrators may create their own AIs; true when never set. Replaced by a permission, read only by the
     * migration of the permissions.
     */
    public Boolean getUserAisAllowed() {
        return userAisAllowed == null || userAisAllowed;
    }

    /** Sets whether users who are not administrators may create their own AIs. */
    public void setUserAisAllowed(Boolean userAisAllowed) {
        this.userAisAllowed = userAisAllowed;
    }

    /** Whether the help assistant is on for everybody. Replaced by a permission, read only by the migration of the permissions. */
    public Boolean getHelpEnabled() {
        return helpEnabled != null && helpEnabled;
    }

    /** Sets whether the help assistant is on for everybody. */
    public void setHelpEnabled(Boolean helpEnabled) {
        this.helpEnabled = helpEnabled;
    }

    /** The uuid of the AI of the help assistant, an AI of an administrator. */
    public String getHelpAiUuid() {
        return helpAiUuid;
    }

    /** Sets the uuid of the AI of the help assistant. */
    public void setHelpAiUuid(String helpAiUuid) {
        this.helpAiUuid = helpAiUuid;
    }

    /** The instructions of the help assistant for administrators, {@code null} or empty for the default. */
    public String getHelpPromptAdmin() {
        return helpPromptAdmin;
    }

    /** Sets the instructions of the help assistant for administrators. */
    public void setHelpPromptAdmin(String helpPromptAdmin) {
        this.helpPromptAdmin = helpPromptAdmin;
    }

    /** The instructions of the help assistant for the other users, {@code null} or empty for the default. */
    public String getHelpPromptUser() {
        return helpPromptUser;
    }

    /** Sets the instructions of the help assistant for the other users. */
    public void setHelpPromptUser(String helpPromptUser) {
        this.helpPromptUser = helpPromptUser;
    }

    /**
     * Whether the limits of the user apply to help questions on a shared help AI. Replaced by the permission, read only by its migration.
     */
    public Boolean getHelpApplyLimits() {
        return helpApplyLimits != null && helpApplyLimits;
    }

    /** Sets whether the limits of the user apply to help questions. */
    public void setHelpApplyLimits(Boolean helpApplyLimits) {
        this.helpApplyLimits = helpApplyLimits;
    }

    /** Whether the help assistant may move through the interface for the user. Replaced by the permission, read only by its migration. */
    public Boolean getHelpInteractions() {
        return helpInteractions != null && helpInteractions;
    }

    /** Sets whether the help assistant may move through the interface for the user. */
    public void setHelpInteractions(Boolean helpInteractions) {
        this.helpInteractions = helpInteractions;
    }

    /** The prompt the agents compact their history with when they have none of their own, blank for the built-in one. */
    public String getDefaultAgentCompactionPrompt() {
        return defaultAgentCompactionPrompt;
    }

    /** Sets the prompt the agents compact their history with. */
    public void setDefaultAgentCompactionPrompt(String defaultAgentCompactionPrompt) {
        this.defaultAgentCompactionPrompt = defaultAgentCompactionPrompt;
    }

    /** Whether the server may not call the webhooks of users about their agents; {@code null} is it may. */
    public Boolean getAgentWebhooksDisabled() {
        return agentWebhooksDisabled;
    }

    /** Sets whether the server may not call the webhooks of users about their agents. */
    public void setAgentWebhooksDisabled(Boolean agentWebhooksDisabled) {
        this.agentWebhooksDisabled = agentWebhooksDisabled;
    }

    /** The system prompt of the agents that have none of their own and whose user has none, blank for the built-in one. */
    public String getDefaultAgentPrompt() {
        return defaultAgentPrompt;
    }

    /** Sets the system prompt of the agents that have none of their own. */
    public void setDefaultAgentPrompt(String defaultAgentPrompt) {
        this.defaultAgentPrompt = defaultAgentPrompt;
    }

    /** Whether the help assistant may read the data of the Admin page for an administrator who asks it. */
    public Boolean getHelpAdminData() {
        return helpAdminData != null && helpAdminData;
    }

    /** Sets whether the help assistant may read the data of the Admin page. */
    public void setHelpAdminData(Boolean helpAdminData) {
        this.helpAdminData = helpAdminData;
    }

    /** The choices of the command bundles, see the field; never null. */
    public JsonObject getCommandBundles() {
        if (commandBundles == null) {
            commandBundles = new JsonObject();
        }
        return commandBundles;
    }

    public void setCommandBundles(JsonObject commandBundles) {
        this.commandBundles = commandBundles;
    }

    /** The storage locations, see the field; never null. */
    public JsonObject getStorageLocations() {
        if (storageLocations == null) {
            storageLocations = new JsonObject();
        }
        return storageLocations;
    }

    /** Sets the storage locations. */
    public void setStorageLocations(JsonObject storageLocations) {
        this.storageLocations = storageLocations;
    }
}
