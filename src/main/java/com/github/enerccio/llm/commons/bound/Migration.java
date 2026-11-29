package com.github.enerccio.llm.commons.bound;

public interface Migration {

    int migrate(int cversion, MigrationType migrationType) throws Exception;

    enum MigrationType {
        DB, APP
    }

}
