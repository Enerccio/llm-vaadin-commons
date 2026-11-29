package com.github.enerccio.llm.commons;

import org.hibernate.community.dialect.SQLiteDialect;

/**
 * The SQLite dialect of Hibernate without the {@code CHECK} constraints Hibernate would generate for enum columns: the schema is Flyway's.
 */
public class SaneSQLiteDialect extends SQLiteDialect {

    @Override
    public String getCheckCondition(String columnName, String[] values) {
        return null;
    }

    @Override
    public String getCheckCondition(String columnName, long min, long max) {
        return null;
    }
}