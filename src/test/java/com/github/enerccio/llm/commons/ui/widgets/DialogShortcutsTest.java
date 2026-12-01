package com.github.enerccio.llm.commons.ui.widgets;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Enter of a dialog clicks its button only while the dialog is open: a second Enter queued before the closed dialog
 * leaves the browser does nothing.
 */
class DialogShortcutsTest {

    // UI.setCurrent keeps a weak reference only
    private UI ui;

    @BeforeEach
    void setUp() {
        ui = new UI();
        UI.setCurrent(ui);
    }

    @AfterEach
    void tearDown() {
        UI.setCurrent(null);
    }

    @Test
    void aButtonInTheFooterIsGuardedByItsDialog() {
        Dialog dialog = new Dialog();
        Button save = new Button("Save");
        dialog.getFooter().add(save);
        dialog.open();
        assertThat(DialogShortcuts.dialogOpen(save)).isTrue();

        dialog.close();
        assertThat(DialogShortcuts.dialogOpen(save)).as("the second Enter after the close").isFalse();
    }

    @Test
    void aButtonInTheContentIsGuardedByItsDialog() {
        Dialog dialog = new Dialog();
        Button save = new Button("Save");
        dialog.add(new VerticalLayout(save));
        dialog.open();
        assertThat(DialogShortcuts.dialogOpen(save)).isTrue();

        dialog.close();
        assertThat(DialogShortcuts.dialogOpen(save)).isFalse();
    }

    @Test
    void aButtonOutsideADialogAlwaysClicks() {
        Button send = new Button("Send");
        ui.add(send);
        assertThat(DialogShortcuts.dialogOpen(send)).isTrue();
    }
}
