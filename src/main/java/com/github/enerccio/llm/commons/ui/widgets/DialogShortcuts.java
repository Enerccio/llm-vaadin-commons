package com.github.enerccio.llm.commons.ui.widgets;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Key;
import com.vaadin.flow.component.KeyModifier;
import com.vaadin.flow.component.Shortcuts;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.textfield.TextArea;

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
 * Use it for the button that does what the dialog is for (Save, Generate, Send), never for a destructive one. Pair it with
 * {@link DialogFocus#onOpen} so the user can type at once.
 */
public final class DialogShortcuts {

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
