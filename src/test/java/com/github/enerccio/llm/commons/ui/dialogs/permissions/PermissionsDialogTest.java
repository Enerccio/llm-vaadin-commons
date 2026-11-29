package com.github.enerccio.llm.commons.ui.dialogs.permissions;

import com.github.enerccio.llm.commons.domain.security.model.Permission;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.service.PermissionService;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.test.ComponentTree;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.combobox.ComboBox;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static com.github.mvysny.kaributesting.v10.LocatorJ._click;
import static com.github.mvysny.kaributesting.v10.LocatorJ._get;
import static com.github.mvysny.kaributesting.v10.LocatorJ._setValue;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link PermissionsDialog} on the server (Karibu), with the platform's editors only ({@code TestPermissionUIFactory}): nothing is
 * stored before Save, Save is off while nothing changed, a delete is for good, only the types the user has none of are offered,
 * the settings of a type (the local addresses of the notifications) are edited folded open, and Exit asks when something
 * changed. The editors of the application's types are tested by the application.
 */
class PermissionsDialogTest extends PlatformUITestBase {

    @Autowired
    private Localization loc;

    @Autowired
    private PermissionService permissionService;

    private User user;

    @BeforeEach
    void setUp() throws Exception {
        user = createUser();
        loginAdmin();
    }

    private PermissionsDialog dialog() {
        PermissionsDialog dialog = new PermissionsDialog(user);
        dialog.create();
        dialog.open();
        return dialog;
    }

    private Button save(PermissionsDialog dialog) {
        return ComponentTree.button(dialog, loc.getValue(L.LABEL_SAVE));
    }

    @SuppressWarnings("unchecked")
    private ComboBox<PermissionType> combo() {
        return _get(ComboBox.class, spec -> spec.withLabel(loc.getValue(L.LABEL_PERMISSION)));
    }

    @Test
    void theUsersPermissionsAndTheOthersOnOffer() throws Exception {
        PermissionsDialog dialog = dialog();

        // a test user is given CREATE_AI
        assertThat(dialog.getTypes()).containsExactly(PermissionType.CREATE_AI);
        assertThat(dialog.getAvailableTypes()).doesNotContain(PermissionType.CREATE_AI).contains(PermissionType.NOTIFICATIONS);
        assertThat(save(dialog).isEnabled()).isFalse();
        assertThat(dialog.isDirty()).isFalse();
        assertThat(dialog.getSettings(PermissionType.CREATE_AI)).as("no settings of its own").isNull();
    }

    @Test
    void aChangeIsStoredOnSaveAndTogglingBackIsNone() throws Exception {
        PermissionsDialog dialog = dialog();

        dialog.setGranted(PermissionType.CREATE_AI, false);
        dialog.setGranted(PermissionType.CREATE_AI, true);
        assertThat(save(dialog).isEnabled()).as("back where it was").isFalse();

        dialog.setGranted(PermissionType.CREATE_AI, false);
        assertThat(permissionService.checkPermissions(user, PermissionType.CREATE_AI)).as("not stored yet").isTrue();
        _click(save(dialog));

        assertThat(permissionService.checkPermissions(user, PermissionType.CREATE_AI)).isFalse();
        assertThat(dialog.isDirty()).isFalse();
    }

    @Test
    void aDeleteIsForGoodAndOnSave() throws Exception {
        PermissionsDialog dialog = dialog();

        dialog.remove(PermissionType.CREATE_AI);

        assertThat(dialog.getAvailableTypes()).contains(PermissionType.CREATE_AI);
        assertThat(permissionService.getPermission(user, PermissionType.CREATE_AI)).as("not before Save").isNotNull();
        _click(save(dialog));
        assertThat(permissionService.getPermission(user, PermissionType.CREATE_AI)).isNull();
    }

    @Test
    void anAddedPermissionIsGivenByTheAdministrator() throws Exception {
        User admin = currentUser;
        PermissionsDialog dialog = dialog();
        Button add = ComponentTree.button(dialog, loc.getValue(L.LABEL_ADD_PERMISSION));
        assertThat(add.isEnabled()).isFalse();

        _setValue(combo(), PermissionType.API);
        _click(add);

        assertThat(dialog.getAvailableTypes()).doesNotContain(PermissionType.API);
        assertThat(permissionService.getPermission(user, PermissionType.API)).as("not stored yet").isNull();
        _click(save(dialog));
        Permission api = permissionService.getPermission(user, PermissionType.API);
        assertThat(api.isGranted()).isTrue();
        assertThat(api.getOwner().getId()).isEqualTo(admin.getId());
    }

    @Test
    void theSettingsOfATypeAreFoldedAndEditedInTheDialog() throws Exception {
        permissionService.setGranted(user, PermissionType.NOTIFICATIONS, true);
        PermissionsDialog dialog = dialog();
        assertThat(dialog.isExpanded(PermissionType.NOTIFICATIONS)).isFalse();
        dialog.setExpanded(PermissionType.NOTIFICATIONS, true);
        assertThat(dialog.isExpanded(PermissionType.NOTIFICATIONS)).isTrue();
        dialog.setExpanded(PermissionType.CREATE_AI, true);
        assertThat(dialog.isExpanded(PermissionType.CREATE_AI)).as("nothing to unfold").isFalse();
        assertThat(dialog.isDirty()).as("folding is not an edit").isFalse();

        Checkbox local = ComponentTree.all(dialog.getSettings(PermissionType.NOTIFICATIONS).getComponent(), Checkbox.class)
                .filter(c -> c.getLabel().equals(loc.getValue(L.LABEL_NOTIFICATIONS_ALLOW_LOCAL))).findFirst().orElseThrow();
        local.setValue(true);
        _click(save(dialog));
        assertThat(permissionService.getPermission(user, PermissionType.NOTIFICATIONS).getNotificationsAllowLocal()).isTrue();

        PermissionsDialog again = dialog();
        Checkbox reopened = ComponentTree.all(again.getSettings(PermissionType.NOTIFICATIONS).getComponent(), Checkbox.class)
                .filter(c -> c.getLabel().equals(loc.getValue(L.LABEL_NOTIFICATIONS_ALLOW_LOCAL))).findFirst().orElseThrow();
        again.setGranted(PermissionType.NOTIFICATIONS, false);
        assertThat(reopened.isEnabled()).as("off with the permission").isFalse();
        _click(save(again));
        assertThat(permissionService.getPermission(user, PermissionType.NOTIFICATIONS).getNotificationsAllowLocal()).isFalse();
    }

    @Test
    void exitAsksOnlyWithChanges() throws Exception {
        PermissionsDialog dialog = dialog();
        _click(ComponentTree.button(dialog, loc.getValue(L.LABEL_EXIT)));
        assertThat(dialog.isOpened()).isFalse();

        PermissionsDialog edited = dialog();
        edited.setGranted(PermissionType.CREATE_AI, false);
        _click(ComponentTree.button(edited, loc.getValue(L.LABEL_EXIT)));
        assertThat(edited.isOpened()).as("asks first").isTrue();
        assertThat(permissionService.checkPermissions(user, PermissionType.CREATE_AI)).isTrue();
    }
}
