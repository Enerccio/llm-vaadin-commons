package com.github.enerccio.llm.commons.ui.widgets;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.KeyModifier;
import com.vaadin.flow.component.Shortcuts;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.dom.DisabledUpdateMode;

import java.util.function.BooleanSupplier;

/**
 * The keyboard shortcut that sends a dialog: it clicks the dialog's main button while the cursor is in one of the given
 * fields. In a single line field (name, number, password) that is <kbd>Enter</kbd>; in a text area, where <kbd>Enter</kbd>
 * starts a new line, it is <kbd>Ctrl+Enter</kbd> (<kbd>Cmd+Enter</kbd> on a Mac), which a single line field accepts too. The
 * field gives up its focus before the click, so what was typed is on the server when the button reads it. A disabled or
 * hidden button does nothing. A {@code null} field is skipped.
 * <p>
 * The key does nothing either once the dialog the button is in is closed: Enter pressed twice (or held) sends two key events
 * before the closed dialog leaves the browser, and the second one would click the button again, so a Save would save twice
 * and a Create create two. A dialog that stays open while its button works (a generator whose button turns into Stop) gives
 * {@link #submitWith(Button, BooleanSupplier, Component...)} whether it works: the key then does nothing, so a second Enter
 * does not stop what the first one started (the button itself still stops it).
 * <p>
 * The button is also disabled when its dialog closes, and enabled again when the browser tells that it has closed the dialog,
 * or when the dialog opens before that (a button disabled before stays disabled). A closed dialog stays in the UI until the
 * browser has closed it, so a double click on the button would otherwise reach its listener twice. A dialog that stays open
 * (a required field was empty) keeps the button enabled. A dialog that is used again may disable the button before it opens
 * ({@code save.setEnabled(false); dialog.open();}): the button then stays disabled. {@code submitWith(button)} without fields
 * gives only this guard.
 * <p>
 * Use it for the button that does what the dialog is for (Save, Generate, Send), never for a destructive one. Pair it with
 * {@link DialogFocus#onOpen} so the user can type at once.
 */
public final class DialogShortcuts {

    /** The data of a button: it is guarded; the dialog it is guarded in; it was disabled by the guard. */
    private static final String GUARDED = DialogShortcuts.class.getName() + ".guarded";
    private static final String GUARDED_IN = DialogShortcuts.class.getName() + ".guardedIn";
    private static final String DISABLED_ON_CLOSE = DialogShortcuts.class.getName() + ".disabledOnClose";

    private DialogShortcuts() {
    }

    /**
     * Makes the keys described above click the button while one of the fields has the focus.
     */
    public static void submitWith(Button button, Component... fields) {
        submitWith(button, () -> false, fields);
    }

    /**
     * Like {@link #submitWith(Button, Component...)}, but the keys do nothing while {@code busy} says the button's work runs:
     * for a button that turns into Stop while it works, so only a click stops it.
     */
    public static void submitWith(Button button, BooleanSupplier busy, Component... fields) {
        for (Component field : fields) {
            if (field == null) {
                continue;
            }
            if (!(field instanceof TextArea)) {
                clickOn(button, busy, field);
            }
            clickOn(button, busy, field, KeyModifier.CONTROL);
            clickOn(button, busy, field, KeyModifier.META);
        }
        guardAgainstClosedDialog(button);
    }

    /**
     * Disables the button when its dialog closes and enables it again when the browser has closed the dialog (or the dialog
     * opens before that). The dialog is found now or when the button is attached, so the button may be put into the dialog
     * after this call.
     */
    private static void guardAgainstClosedDialog(Button button) {
        if (ComponentUtil.getData(button, GUARDED) != null) {
            return;
        }
        ComponentUtil.setData(button, GUARDED, Boolean.TRUE);
        guard(button);
        button.addAttachListener(event -> guard(button));
    }

    private static void guard(Button button) {
        Dialog dialog = button.findAncestor(Dialog.class);
        if (dialog == null || ComponentUtil.getData(button, GUARDED_IN) == dialog) {
            return;
        }
        ComponentUtil.setData(button, GUARDED_IN, dialog);
        dialog.addOpenedChangeListener(event -> {
            if (!event.isOpened()) {
                if (button.isEnabled()) {
                    button.setEnabled(false);
                    ComponentUtil.setData(button, DISABLED_ON_CLOSE, Boolean.TRUE);
                }
            } else {
                // opened again before the browser told that it was closed
                enableAgain(button);
            }
        });
        // the browser has closed the dialog (the event of the dialog's own removal from the page): nothing clicks the button
        // any more, and what the caller does with the button from now on (disabling it for the next opening) is kept
        dialog.getElement().addEventListener("closed", _ -> {
            if (!dialog.isOpened()) {
                enableAgain(button);
            }
        }).allowInert().setDisabledUpdateMode(DisabledUpdateMode.ALWAYS);
    }

    /** Enables a button that the guard disabled; one that was disabled by its owner is left as it is. */
    private static void enableAgain(Button button) {
        if (ComponentUtil.getData(button, DISABLED_ON_CLOSE) != null) {
            ComponentUtil.setData(button, DISABLED_ON_CLOSE, null);
            button.setEnabled(true);
        }
    }

    /**
     * Registers Enter with the modifiers on the field; the button is the owner of the shortcut, so Vaadin skips it while the
     * button is disabled or hidden.
     */
    private static void clickOn(Button button, BooleanSupplier busy, Component field, KeyModifier... modifiers) {
        Shortcuts.addShortcutListener(button, () -> {
            if (dialogOpen(button) && !busy.getAsBoolean()) {
                button.click();
            }
        }, Key.ENTER, modifiers).listenOn(field).resetFocusOnActiveElement();
    }

    /**
     * Whether the dialog the button is in is open; a button outside a dialog always is.
     */
    static boolean dialogOpen(Button button) {
        Dialog dialog = button.findAncestor(Dialog.class);
        return dialog == null || dialog.isOpened();
    }
}
