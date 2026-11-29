package com.github.enerccio.llm.commons.domain;

import com.github.enerccio.llm.commons.domain.model.impl.settings.AppSettings;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.SettingService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.github.enerccio.llm.commons.test.TestUserSetting;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The settings ({@code SettingServiceImpl}): one row per class and user, one per class for the installation, created when
 * first asked for; {@code find} never creates one.
 */
class SettingServiceTest extends PlatformTestBase {

    @Autowired
    private SettingService settingService;

    @Test
    void theUserSettingsOfTheApplicationAreItsClass() throws Exception {
        login();

        assertThat(settingService.getUserSettingClass()).isEqualTo(TestUserSetting.class);
        assertThat(settingService.getUserSetting()).isInstanceOf(TestUserSetting.class);
    }

    @Test
    void oneRowPerUserCreatedWhenFirstAskedFor() throws Exception {
        User first = login();
        assertThat(settingService.find(TestUserSetting.class, userService.find(first.getId()))).as("find does not create").isNull();

        TestUserSetting mine = settingService.getOrCreate(TestUserSetting.class);

        assertThat(settingService.getOrCreate(TestUserSetting.class).getId()).isEqualTo(mine.getId());
        assertThat(settingService.find(TestUserSetting.class, userService.find(first.getId())).getId()).isEqualTo(mine.getId());
        login();
        assertThat(settingService.getOrCreate(TestUserSetting.class).getId()).as("another user's own").isNotEqualTo(mine.getId());
    }

    @Test
    void theSettingsOfTheInstallationAreOneRow() throws Exception {
        login();
        AppSettings app = settingService.getOrCreateApp(AppSettings.class);
        login();

        assertThat(settingService.getOrCreateApp(AppSettings.class).getId()).isEqualTo(app.getId());
        assertThat(settingService.find(AppSettings.class, null).getId()).isEqualTo(app.getId());
    }
}
