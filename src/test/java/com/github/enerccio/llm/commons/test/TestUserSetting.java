package com.github.enerccio.llm.commons.test;

import com.github.enerccio.llm.commons.domain.model.impl.settings.BaseUserSetting;
import jakarta.persistence.Entity;

/**
 * The user settings of the platform's own tests: an application has its own subclass of {@link BaseUserSetting}
 * (for example a {@code UserSetting}), the platform none. The discriminator is the simple name of the class, as {@code Setting}
 * writes it into {@code DTYPE}.
 */
@Entity
public class TestUserSetting extends BaseUserSetting {
}
