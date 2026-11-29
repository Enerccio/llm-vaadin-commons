package com.github.enerccio.llm.commons.ui.dialogs.permissions;

import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;

/** Creates the settings components of the permission types. */
public interface PermissionUIFactory {

    /** The settings component of the permission type, {@code null} when it has no settings. */
    PermissionUIComponent createComponent(PermissionType permissionType);

}
