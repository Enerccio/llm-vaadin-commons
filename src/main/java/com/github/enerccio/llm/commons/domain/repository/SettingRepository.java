package com.github.enerccio.llm.commons.domain.repository;

import com.github.enerccio.llm.commons.domain.model.Setting;
import com.github.enerccio.llm.commons.domain.security.model.User;

/** The repository of the settings. */
public interface SettingRepository extends ExtendableRepository<Setting> {

    /** The setting of the installation of the class, {@code null} when it was never saved. */
    <T extends Setting> T findAppSetting(Class<T> clazz) throws Exception;
    /** The setting of the class of the user, {@code null} when it was never saved. */
    <T extends Setting> T findSetting(Class<T> clazz, User user) throws Exception;
    /** The id of the setting of the installation of the class, {@code null} when it was never saved. */
    Long findAppSettingId(Class<? extends Setting> clazz) throws Exception;
    /** The id of the setting of the class of the user, {@code null} when it was never saved. */
    Long findSettingId(Class<? extends Setting> clazz, User user) throws Exception;

}
