package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.ui.JavascriptLibrary;
import com.vaadin.flow.component.login.LoginI18n;
import com.vaadin.flow.component.login.LoginOverlay;


/**
 * This permissive variant allows empty password because vaadin is validating normally.
 * This is required for empty password logins which are checked in validator
 */
public class PermissiveLoginOverlay extends LoginOverlay {

    /** A login overlay without the validation of the password. */
    public PermissiveLoginOverlay() {
        disablePasswordValidation();
    }

    /** A login overlay with the texts, without the validation of the password. */
    public PermissiveLoginOverlay(LoginI18n i18n) {
        super(i18n);
        disablePasswordValidation();
    }

    private void disablePasswordValidation() {
        JavascriptLibrary.disableLoginPasswordValidation(getElement());
    }
}
