package com.github.enerccio.llm.commons.ui.dialogs.permissions;

import com.github.enerccio.llm.commons.domain.security.model.Permission;
import com.vaadin.flow.component.Component;

/** The settings of a permission type in the permissions dialog. */
public interface PermissionUIComponent {

    /** The component of the settings. */
    Component getComponent();
    /** Shows the settings of the permission. */
    void model2component(Permission permission);
    /** Writes the settings into the permission. */
    void component2model(Permission permission);
    /** Sets what runs when the user changes a setting. */
    void onChange(Runnable runnable);

    /**
     * Called when the permission is granted or taken away in the dialog, and when the component is made; for settings
     * that make sense only while it is granted (sub-permissions).
     */
    default void onGrantedChanged(boolean granted) {
    }

}
