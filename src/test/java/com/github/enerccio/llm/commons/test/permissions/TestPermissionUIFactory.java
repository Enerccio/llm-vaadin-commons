package com.github.enerccio.llm.commons.test.permissions;

import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.ui.dialogs.permissions.NotificationsPermissionComponent;
import com.github.enerccio.llm.commons.ui.dialogs.permissions.PermissionUIComponent;
import com.github.enerccio.llm.commons.ui.dialogs.permissions.PermissionUIFactory;

/**
 * The editors of the permission types in the tests of the platform: the platform's own one of the notifications, no settings
 * for the others (an application gives the editors of its types).
 */
public class TestPermissionUIFactory implements PermissionUIFactory {

    @Override
    public PermissionUIComponent createComponent(PermissionType permissionType) {
        return permissionType == PermissionType.NOTIFICATIONS ? new NotificationsPermissionComponent() : null;
    }
}
