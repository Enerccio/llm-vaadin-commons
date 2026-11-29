package com.github.enerccio.llm.commons.test;

import com.github.enerccio.llm.commons.domain.model.impl.settings.BaseUserSetting;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

/**
 * The user settings of the platform's own tests: an application has its own subclass of {@link BaseUserSetting}
 * (for example a {@code UserSetting}), the platform none. The same discriminator an application would use, so the table looks alike.
 */
@Entity
@DiscriminatorValue("UserSetting")
public class TestUserSetting extends BaseUserSetting {
}
