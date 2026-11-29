package com.github.enerccio.llm.commons.ui.dialogs.permissions;

import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;

public interface PermissionUIFactory {

    PermissionUIComponent createComponent(PermissionType permissionType);

}
