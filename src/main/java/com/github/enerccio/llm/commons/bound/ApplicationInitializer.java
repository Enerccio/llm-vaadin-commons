package com.github.enerccio.llm.commons.bound;

import com.github.enerccio.llm.commons.bound.Migration.MigrationType;
import com.github.enerccio.llm.commons.domain.model.impl.settings.AppSettings;
import com.github.enerccio.llm.commons.domain.service.SettingService;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import com.github.enerccio.llm.commons.domain.service.ApplicationWork;

/**
 * Runs the application's {@link Migration}s of the data (not of the schema, which is Flyway's) when it starts: the ones of the database
 * version and the ones of the application version, from the versions stored in {@code AppSettings} up to the ones set here.
 */
public class ApplicationInitializer implements InitializingBean {

    @Autowired
    private SettingService settingService;

    private int appVersion;
    private int dbVersion;
    private List<Migration> migrations = new ArrayList<>();

    @Override
    public void afterPropertiesSet() throws Exception {
        // the migrations rewrite the rows of every user: the application's own work
        ApplicationWork.call(() -> {
            initializeAndMigrateAppDB();
            return null;
        });
    }

    private void initializeAndMigrateAppDB() throws Exception {
        AppSettings settings = settingService.getOrCreateApp(AppSettings.class);

        int dbVer = settings.getDbVersion();
        if (dbVer < dbVersion) {
            for (Migration migration : migrations) {
                dbVer = migration.migrate(dbVer, MigrationType.DB);
            }
            settings.setDbVersion(dbVer);
        }

        int appVer = settings.getAppVersion();
        if (appVer < appVersion) {
            for (Migration migration : migrations) {
                appVer = migration.migrate(appVer, MigrationType.APP);
            }
            settings.setAppVersion(appVer);
        }

        settingService.save(settings);
    }

    /** The version of the application's data, set in its Spring XML. */
    public int getAppVersion() {
        return appVersion;
    }

    /** Sets the version of the application's data. */
    public void setAppVersion(int appVersion) {
        this.appVersion = appVersion;
    }

    /** The version of the database data, set in its Spring XML. */
    public int getDbVersion() {
        return dbVersion;
    }

    /** Sets the version of the database data. */
    public void setDbVersion(int dbVersion) {
        this.dbVersion = dbVersion;
    }

    /** The migrations, run in this order. */
    public List<Migration> getMigrations() {
        return migrations;
    }

    /** Sets the migrations, run in this order. */
    public void setMigrations(List<Migration> migrations) {
        this.migrations = migrations;
    }
}
