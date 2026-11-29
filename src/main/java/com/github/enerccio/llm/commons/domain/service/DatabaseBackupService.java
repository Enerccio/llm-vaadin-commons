package com.github.enerccio.llm.commons.domain.service;

import java.io.File;
import java.util.Date;
import java.util.List;

/**
 * The backups of the database: made by hand or on the schedule, imported, downloaded, deleted, and restored on the next start. An
 * administrator's service.
 */
public interface DatabaseBackupService {

    /** Makes a consistent copy of the database in the backup folder. */
    DatabaseBackup createBackup() throws Exception;

    /** The backups in the backup folder, newest first. */
    List<DatabaseBackup> getBackups() throws Exception;

    /** The file of the backup. */
    File getBackupFile(DatabaseBackup backup) throws Exception;

    /**
     * Copies an uploaded database into the backup folder.
     *
     * @throws IllegalArgumentException when the file is not a database of the application this version can restore (see
     *                                  {@link com.github.enerccio.llm.commons.DatabaseCheck}), the message says why
     */
    DatabaseBackup importBackup(String fileName, File source) throws Exception;

    /** Deletes the backup. */
    void deleteBackup(DatabaseBackup backup) throws Exception;

    /**
     * Stages the backup to replace the database on the next start.
     *
     * @throws IllegalArgumentException when the backup can't be restored, like {@link #importBackup(String, File)}
     */
    void scheduleRestore(DatabaseBackup backup) throws Exception;

    /** Cancels the restore that waits for the next start. */
    void cancelRestore() throws Exception;

    /** Whether a restore waits for the next start. */
    boolean isRestorePending() throws Exception;

    /** The size of the database file in bytes. */
    long getDatabaseSize() throws Exception;

    /**
     * Current backup schedule from {@link com.github.enerccio.llm.commons.domain.model.impl.settings.AppSettings}.
     */
    BackupSchedule getSchedule() throws Exception;

    /**
     * Saves the schedule and restarts the scheduled job with it. Administrators only.
     *
     * @throws IllegalArgumentException when the cron expression is invalid
     * @throws SecurityException when the current user is not an administrator
     */
    BackupSchedule updateSchedule(boolean enabled, String cron, int keep) throws Exception;

    /**
     * @return when the scheduled job runs next, {@code null} when scheduled backups are off
     */
    Date getNextScheduledBackup();

    /**
     * Creates a scheduled backup and deletes scheduled backups over the configured count. Called by the scheduled
     * job (which goes around this method: it runs without a user), never deletes manual backups. Administrators only.
     */
    DatabaseBackup createScheduledBackup() throws Exception;

    /**
     * @param lastRun last scheduled backup, {@code null} if none was made yet
     */
    record BackupSchedule(boolean enabled, String cron, int keep, Date lastRun) {
    }

    /** A backup: its file name, when it was made and its size. */
    class DatabaseBackup {
        private String name;
        private Date creation;
        private long size;
        private boolean scheduled;

        /** The file name of the backup. */
        public String getName() {
            return name;
        }

        /** Sets the file name of the backup. */
        public void setName(String name) {
            this.name = name;
        }

        /** When the backup was made. */
        public Date getCreation() {
            return creation;
        }

        /** Sets when the backup was made. */
        public void setCreation(Date creation) {
            this.creation = creation;
        }

        /** The size of the backup in bytes. */
        public long getSize() {
            return size;
        }

        /** Sets the size of the backup in bytes. */
        public void setSize(long size) {
            this.size = size;
        }

        /**
         * Made by the backup schedule (and rotated by it), not by an administrator.
         */
        public boolean isScheduled() {
            return scheduled;
        }

        /** Sets the value of {@link #isScheduled()}. */
        public void setScheduled(boolean scheduled) {
            this.scheduled = scheduled;
        }
    }
}
