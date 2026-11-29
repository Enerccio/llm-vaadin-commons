package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.concurrent.atomic.AtomicInteger;

import static com.github.mvysny.kaributesting.v10.LocatorJ._click;
import static com.github.mvysny.kaributesting.v10.LocatorJ._find;
import static com.github.mvysny.kaributesting.v10.LocatorJ._get;
import static com.github.mvysny.kaributesting.v10.LocatorJ._setValue;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link UserDialog} on the server (Karibu): an administrator creates and edits users, the checks of the form (passwords that
 * differ, a login that is taken, the last administrator), the reset of a password with its question, the user's own dialog
 * with the current password, and the dialog of the first user.
 */
class UserDialogTest extends PlatformUITestBase {

    @Autowired
    private Localization loc;

    private UserDialog open(UserDialog dialog) {
        dialog.create();
        dialog.open();
        return dialog;
    }

    private void type(L label, String value) {
        if (label == L.LABEL_USERNAME || label == L.LABEL_USER_FULLNAME) {
            _setValue(_get(TextField.class, spec -> spec.withLabel(loc.getValue(label))), value);
        } else {
            _setValue(_get(PasswordField.class, spec -> spec.withLabel(loc.getValue(label))), value);
        }
    }

    private Checkbox checkbox(L label) {
        return _get(Checkbox.class, spec -> spec.withLabel(loc.getValue(label)));
    }

    private void ok() {
        _click(button(loc.getValue(L.LABEL_OK)));
    }

    @Test
    void anAdministratorCreatesAUser() throws Exception {
        loginAdmin();
        AtomicInteger saved = new AtomicInteger();
        UserDialog dialog = new UserDialog(false);
        dialog.setOnSave(saved::incrementAndGet);
        open(dialog);
        String login = uniqueName("new");

        type(L.LABEL_USERNAME, "  " + login + " ");
        type(L.LABEL_USER_FULLNAME, "New Person");
        type(L.LABEL_PASSWORD, "a good password 1");
        type(L.LABEL_PASSWORD_AGAIN, "a good password 1");
        _setValue(checkbox(L.LABEL_ADMINISTRATOR), true);
        ok();

        assertThat(saved).hasValue(1);
        assertThat(dialog.isOpened()).isFalse();
        User created = userService.findByName(login);
        assertThat(created.getFullName()).isEqualTo("New Person");
        assertThat(created.isAdmin()).isTrue();
        assertThat(userService.authenticate(login, "a good password 1")).isTrue();
    }

    @Test
    void passwordsThatDifferAreRefused() throws Exception {
        loginAdmin();
        UserDialog dialog = open(new UserDialog(false));
        String login = uniqueName("new");

        type(L.LABEL_USERNAME, login);
        type(L.LABEL_PASSWORD, "one password");
        type(L.LABEL_PASSWORD_AGAIN, "another password");
        ok();

        assertThat(notifications()).contains(loc.getValue(L.MSG_PASSWORDS_DO_NOT_MATCH));
        assertThat(dialog.isOpened()).isTrue();
        assertThat(userService.findByName(login)).isNull();
    }

    @Test
    void aTakenLoginIsRefused() throws Exception {
        loginAdmin();
        User existing = createUser();
        open(new UserDialog(false));

        type(L.LABEL_USERNAME, existing.getLogin());
        type(L.LABEL_PASSWORD, "pw 12345678");
        type(L.LABEL_PASSWORD_AGAIN, "pw 12345678");
        ok();

        assertThat(notifications()).contains(loc.getValue(L.MSG_LOGIN_ALREADY_EXISTS));
    }

    @Test
    void theLastAdministratorStaysOne() throws Exception {
        User admin = loginAdmin();
        // the other administrators of the shared test database count too: this one is the last only when it is alone
        boolean last = userService.isLastAdmin(admin);
        UserDialog dialog = open(new UserDialog(userService.find(admin.getId()), false));

        _setValue(checkbox(L.LABEL_ADMINISTRATOR), false);
        ok();

        if (last) {
            assertThat(notifications()).contains(loc.getValue(L.MSG_CANNOT_DELETE_LAST_ADMIN));
            assertThat(userService.find(admin.getId()).isAdmin()).isTrue();
        } else {
            assertThat(dialog.isOpened()).isFalse();
        }
    }

    @Test
    void anEditKeepsThePasswordAndAResetAsksFirst() throws Exception {
        loginAdmin();
        User user = createUser();
        open(new UserDialog(userService.find(user.getId()), false));

        assertThat(_get(TextField.class, spec -> spec.withLabel(loc.getValue(L.LABEL_USERNAME))).getValue()).isEqualTo(user.getLogin());
        type(L.LABEL_USER_FULLNAME, "Renamed Person");
        ok();
        assertThat(userService.find(user.getId()).getFullName()).isEqualTo("Renamed Person");
        assertThat(userService.authenticate(user.getLogin(), DEFAULT_PASSWORD)).as("empty fields keep the password").isTrue();

        open(new UserDialog(userService.find(user.getId()), false));
        _setValue(checkbox(L.LABEL_CLEAR_PASSWORD), true);
        assertThat(_get(PasswordField.class, spec -> spec.withLabel(loc.getValue(L.LABEL_PASSWORD))).isEnabled()).isFalse();
        ok();
        assertThat(userService.authenticate(user.getLogin(), DEFAULT_PASSWORD)).as("not before the answer").isTrue();
        _click(button(loc.getValue(L.LABEL_YES)));

        assertThat(userService.authenticate(user.getLogin(), DEFAULT_PASSWORD)).isFalse();
    }

    @Test
    void theOwnDialogAsksForTheCurrentPassword() throws Exception {
        User user = login();
        UserDialog dialog = new UserDialog(userService.find(user.getId()), true);
        dialog.setSelfEdit(true);
        open(dialog);

        assertThat(_find(Checkbox.class, spec -> spec.withLabel(loc.getValue(L.LABEL_ADMINISTRATOR)))).as("hidden")
                .allMatch(c -> !c.isVisible());
        type(L.LABEL_CURRENT_PASSWORD, "wrong");
        type(L.LABEL_PASSWORD, "a newer password 2");
        type(L.LABEL_PASSWORD_AGAIN, "a newer password 2");
        ok();
        assertThat(dialog.isOpened()).isTrue();
        assertThat(userService.authenticate(user.getLogin(), DEFAULT_PASSWORD)).isTrue();

        type(L.LABEL_CURRENT_PASSWORD, DEFAULT_PASSWORD);
        ok();
        assertThat(dialog.isOpened()).isFalse();
        assertThat(userService.authenticate(user.getLogin(), "a newer password 2")).isTrue();
    }

    @Test
    void theFirstUserIsAnAdministratorAndCanNotCancel() throws Exception {
        UserDialog dialog = new UserDialog(false);
        dialog.setFirstTime(true);
        open(dialog);

        Checkbox admin = checkbox(L.LABEL_ADMINISTRATOR);
        assertThat(admin.getValue()).isTrue();
        assertThat(admin.isEnabled()).isFalse();
        assertThat(_find(com.vaadin.flow.component.button.Button.class, spec -> spec.withText(loc.getValue(L.LABEL_CANCEL)))).isEmpty();
        assertThat(dialog.isCloseOnEsc()).isFalse();
    }
}
