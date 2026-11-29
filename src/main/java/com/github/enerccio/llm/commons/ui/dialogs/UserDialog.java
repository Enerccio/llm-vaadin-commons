package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.security.LoginRules;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.traits.*;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.github.enerccio.llm.commons.ui.widgets.DialogFocus;
import com.github.enerccio.llm.commons.ui.widgets.DialogShortcuts;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.ModalityMode;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.textfield.PasswordField;
import com.vaadin.flow.component.textfield.TextField;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

/** The dialog that creates or edits a user: login, name, password and, for an administrator, the admin flag and the account actions. */
@Configurable
@Extendable
public class UserDialog extends Dialog implements LLMInteract {

    @Autowired
    private Localization loc;

    @Autowired
    private UserService userService;

    @Autowired
    private Configuration configuration;

    private boolean firstTime; // forces admin creation, admin should be checked, cancel should be disabled
    private boolean selfEdit; // user edits own account, admin flag can't be changed
    private Runnable onSave;

    private User user;

    private TextField loginField;
    private TextField fullNameField;
    private PasswordField currentPassword;
    private PasswordField passwordField;
    private PasswordField passwordRepeatField;
    private Checkbox clearPasswordCheckbox;
    private Checkbox unlockCheckbox;
    private Checkbox clearSavedLoginsCheckbox;
    private Checkbox logoutEverywhereCheckbox;
    private Checkbox isAdminCheckbox;
    private final boolean openedFromUser;

    /** A dialog that creates a new user; {@code openedFromUser} is true when users edit their own account. */
    public UserDialog(boolean openedFromUser) {
        this(new User(), openedFromUser);
    }

    /** A dialog that edits the user; {@code openedFromUser} is true when users edit their own account (with the current password). */
    public UserDialog(User user, boolean openedFromUser) {
        this.user = user != null ? user : new User();
        this.openedFromUser = openedFromUser;
    }

    /** Builds the dialog and opens it. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "formLayout", type = FormLayout.class),
                    @APILocals(name = "saveButton", type = Button.class),
                    @APILocals(name = "buttons", type = HorizontalLayout.class),
                    @APILocals(name = "cancelButton", type = Button.class)})
    public void create() {
        setCloseOnEsc(!firstTime);
        setCloseOnOutsideClick(!firstTime);
        setWidth("480px");
        setModality(ModalityMode.STRICT);

        if (firstTime) {
            setHeaderTitle(loc.getValue(L.LABEL_LOGIN));
        } else if (selfEdit) {
            setHeaderTitle(loc.getValue(L.LABEL_CHANGE_PASSWORD));
        } else {
            setHeaderTitle(user.getId() == null ? loc.getValue(L.LABEL_NEW_USER) : loc.getValue(L.LABEL_EDIT_USER));
        }

        FormLayout formLayout = new FormLayout();

        loginField = new TextField(loc.getValue(L.LABEL_USERNAME));
        loginField.setRequired(true);
        loginField.setWidthFull();

        fullNameField = new TextField(loc.getValue(L.LABEL_USER_FULLNAME));
        fullNameField.setWidthFull();

        if (openedFromUser) {
            currentPassword = new PasswordField(loc.getValue(L.LABEL_CURRENT_PASSWORD));
            currentPassword.setWidthFull();
        }

        passwordField = new PasswordField(loc.getValue(L.LABEL_PASSWORD));
        passwordField.setRequired(true);
        passwordField.setWidthFull();

        passwordRepeatField = new PasswordField(loc.getValue(L.LABEL_PASSWORD_AGAIN));
        passwordRepeatField.setRequired(true);
        passwordRepeatField.setWidthFull();

        DialogFocus.onOpen(this, openedFromUser ? currentPassword : loginField);

        // only an administrator editing an existing account can remove its password (forgotten password reset)
        clearPasswordCheckbox = new Checkbox(loc.getValue(L.LABEL_CLEAR_PASSWORD));
        clearPasswordCheckbox.setVisible(!openedFromUser && !firstTime && user.getId() != null);
        clearPasswordCheckbox.addValueChangeListener(e -> {
            passwordField.clear();
            passwordRepeatField.clear();
            passwordField.setEnabled(!e.getValue());
            passwordRepeatField.setEnabled(!e.getValue());
        });

        // offered only while the account has failed logins on record
        unlockCheckbox = new Checkbox(loc.getValue(L.LABEL_UNLOCK_ACCOUNT));
        unlockCheckbox.setVisible(!openedFromUser && !firstTime && user.getId() != null
                && (user.getFailedLogins() > 0 || user.getLockedUntil() > 0));

        // offered only while the account has saved logins on record
        clearSavedLoginsCheckbox = new Checkbox(loc.getValue(L.LABEL_CLEAR_SAVED_LOGINS));
        clearSavedLoginsCheckbox.setVisible(!openedFromUser && !firstTime && user.getId() != null
                && StringUtils.isNotBlank(user.getSavedLogins()));

        // the user's own dialog: ends the other sessions of the account and all of its saved logins, this session stays
        logoutEverywhereCheckbox = new Checkbox(loc.getValue(L.LABEL_LOG_OUT_EVERYWHERE_ELSE));
        logoutEverywhereCheckbox.setVisible(openedFromUser);

        isAdminCheckbox = new Checkbox(loc.getValue(L.LABEL_ADMINISTRATOR));

        if (firstTime) {
            isAdminCheckbox.setValue(true);
            isAdminCheckbox.setEnabled(false);
        } else {
            isAdminCheckbox.setValue(user.isAdmin());
            isAdminCheckbox.setVisible(!selfEdit);
        }

        if (user.getId() != null) {
            loginField.setValue(StringUtils.defaultString(user.getLogin()));
            fullNameField.setValue(StringUtils.defaultString(user.getFullName()));
        }

        if (openedFromUser)
            formLayout.add(loginField, fullNameField, currentPassword, passwordField, passwordRepeatField, logoutEverywhereCheckbox, isAdminCheckbox);
        else
            formLayout.add(loginField, fullNameField, passwordField, passwordRepeatField, clearPasswordCheckbox, unlockCheckbox, clearSavedLoginsCheckbox, isAdminCheckbox);
        add(formLayout);

        Button saveButton = new Button(loc.getValue(L.LABEL_OK), event -> save());
        saveButton.setThemeName("primary");

        HorizontalLayout buttons = new HorizontalLayout();
        buttons.setWidthFull();
        buttons.setJustifyContentMode(FlexComponent.JustifyContentMode.END);

        if (!firstTime) {
            Button cancelButton = new Button(loc.getValue(L.LABEL_CANCEL), event -> close());
            buttons.add(cancelButton);
        }

        buttons.add(saveButton);
        getFooter().add(buttons);
        DialogShortcuts.submitWith(saveButton, loginField, fullNameField, passwordField, passwordRepeatField);
        if (currentPassword != null) {
            DialogShortcuts.submitWith(saveButton, currentPassword);
        }
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "login", type = String.class),
                    @APILocals(name = "fullName", type = String.class),
                    @APILocals(name = "password", type = String.class),
                    @APILocals(name = "passwordRepeat", type = String.class),
                    @APILocals(name = "currentPasswordValue", type = String.class),
                    @APILocals(name = "e", type = Exception.class),
                    @APILocals(name = "continueWithSave", type = Runnable.class)})
    private void save() {
        String login = loginField.getValue();
        String fullName = fullNameField.getValue();
        String password = passwordField.getValue();
        String passwordRepeat = passwordRepeatField.getValue();
        boolean clearPassword = clearPasswordCheckbox.getValue();

        if (StringUtils.isBlank(login)) {
            Notification.warning(loc.getValue(L.MSG_VALIDATION_FAILED_CANT_SAVE));
            return;
        }

        if (openedFromUser) {
            String currentPasswordValue = currentPassword.getValue();
            try {
                if (!userService.authenticate(user.getLogin(), currentPasswordValue, UIUtils.clientAddress(configuration))) {
                    Notification.warning(loc.getValue(L.MSG_VALIDATION_FAILED_CANT_SAVE));
                    return;
                }
            } catch (Exception e) {
                UIUtils.internalServerError(loc, e);
                return;
            }
        }

        if (user.getId() == null || StringUtils.isNotBlank(password) || StringUtils.isNotBlank(passwordRepeat)) {
            if (!Strings.CS.equals(password, passwordRepeat)) {
                Notification.warning(loc.getValue(L.MSG_PASSWORDS_DO_NOT_MATCH));
                return;
            }
        }

        // a login that stays is not judged: a user from before the rules keeps theirs
        if (!login.trim().equals(user.getLogin()) && !LoginRules.isValid(login.trim())) {
            Notification.warning(loc.getValue(L.MSG_LOGIN_NOT_ALLOWED));
            return;
        }

        try {
            if (!userService.isLoginAvailable(user, login.trim())) {
                Notification.warning(loc.getValue(L.MSG_LOGIN_ALREADY_EXISTS));
                return;
            }
            if (user.getId() != null && !isAdminCheckbox.getValue() && userService.isLastAdmin(user)) {
                Notification.warning(loc.getValue(L.MSG_CANNOT_DELETE_LAST_ADMIN));
                return;
            }

            Runnable continueWithSave = () -> {
                try {
                    if (user.getId() != null) {
                        // the row as it is now: a login (the current password above, or the user's own somewhere else)
                        // writes it, and a copy from the opening of the dialog would be a stale save
                        user = userService.find(user.getId());
                    }
                    user.setLogin(login.trim());
                    user.setFullName(fullName != null ? fullName.trim() : null);
                    user.setAdmin(isAdminCheckbox.getValue());

                    // first what the form holds: changePassword saves the stored user, not this copy, so a login or a
                    // name changed together with the password would be lost
                    if (user.getId() == null) {
                        // with the password in one step: the first user is created before anybody is logged in
                        user = userService.create(user, password);
                    } else {
                        user = userService.save(user);
                        if (clearPassword) {
                            userService.clearPassword(user);
                        } else if (StringUtils.isNotBlank(password)) {
                            userService.changePassword(user, password);
                        }
                    }

                    if (unlockCheckbox.getValue()) {
                        userService.unlock(user);
                    }

                    // clearPassword and changePassword drop the saved logins already
                    if (clearSavedLoginsCheckbox.getValue() && !clearPassword && StringUtils.isBlank(password)) {
                        userService.clearSavedLogins(user);
                    }

                    // a new password logs the user out everywhere else already
                    if (openedFromUser && logoutEverywhereCheckbox.getValue() && StringUtils.isBlank(password)) {
                        userService.logoutEverywhere(user);
                    }

                    close();

                    if (onSave != null) {
                        onSave.run();
                    }
                } catch (Exception e) {
                    UIUtils.internalServerError(loc, e);
                }
            };

            // existing user with empty password fields keeps the current password
            if (clearPassword) {
                ConfirmDialog.show(loc.getValue(L.MSG_CLEAR_PASSWORD_WARNING), continueWithSave);
            } else if (user.getId() == null && StringUtils.isBlank(password)) {
                ConfirmDialog.show(loc.getValue(L.MSG_NO_PASSWORD_WARNING), continueWithSave);
            } else {
                continueWithSave.run();
            }
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    /** Whether the dialog creates the first user, an administrator, and can't be cancelled. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = boolean.class))
    public boolean isFirstTime() {
        return firstTime;
    }

    /** Sets whether the dialog creates the first user. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "firstTime", type = boolean.class)})
    public void setFirstTime(boolean firstTime) {
        this.firstTime = firstTime;
    }

    /** Whether users edit their own account, without changing the admin flag. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = boolean.class))
    public boolean isSelfEdit() {
        return selfEdit;
    }

    /** Sets whether users edit their own account. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "selfEdit", type = boolean.class)})
    public void setSelfEdit(boolean selfEdit) {
        this.selfEdit = selfEdit;
    }

    /** What runs after the user was saved. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = Runnable.class))
    public Runnable getOnSave() {
        return onSave;
    }

    /** Sets what runs after the user was saved. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "onSave", type = Runnable.class)})
    public void setOnSave(Runnable onSave) {
        this.onSave = onSave;
    }
}