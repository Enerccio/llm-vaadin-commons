package com.github.enerccio.llm.commons.bound;

/** A step of the data of the application run at its start by {@link ApplicationInitializer}. */
public interface Migration {

    /** Migrates the data from version {@code cversion} and returns the version it is at now (the same when there was nothing to do). */
    int migrate(int cversion, MigrationType migrationType) throws Exception;

    /** Which version a migration is run for: the database data or the application data. */
    enum MigrationType {
        DB, APP
    }

}
