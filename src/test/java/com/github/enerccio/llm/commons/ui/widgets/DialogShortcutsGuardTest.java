package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.github.mvysny.kaributesting.v10.MockVaadin;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static com.github.mvysny.kaributesting.v10.LocatorJ._click;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link DialogShortcuts} on the server (Karibu): the button of a dialog is disabled when the dialog closes, so the second
 * click of a double click does nothing, and enabled again when the dialog opens.
 */
class DialogShortcutsGuardTest extends PlatformUITestBase {

    @Test
    void theButtonIsDisabledWhileItsDialogIsClosed() {
        Dialog dialog = new Dialog();
        AtomicInteger saves = new AtomicInteger();
        Button save = new Button("Save", event -> {
            saves.incrementAndGet();
            dialog.close();
        });
        TextField name = new TextField();
        // the guard first, the button goes into the dialog after
        DialogShortcuts.submitWith(save, name);
        dialog.add(name);
        dialog.getFooter().add(save);
        dialog.open();
        MockVaadin.clientRoundtrip();

        _click(save);
        assertThat(save.isEnabled()).isFalse();
        assertThatThrownBy(() -> _click(save)).isInstanceOf(IllegalStateException.class);
        assertThat(saves).hasValue(1);

        dialog.open();
        MockVaadin.clientRoundtrip();
        assertThat(save.isEnabled()).isTrue();
        _click(save);
        assertThat(saves).hasValue(2);
    }

    @Test
    void aButtonDisabledBeforeStaysDisabled() {
        Dialog dialog = new Dialog();
        Button save = new Button("Save");
        save.setEnabled(false);
        dialog.getFooter().add(save);
        DialogShortcuts.submitWith(save);
        dialog.open();
        MockVaadin.clientRoundtrip();

        dialog.close();
        dialog.open();
        MockVaadin.clientRoundtrip();
        assertThat(save.isEnabled()).isFalse();
    }

    @Test
    void aDialogThatStaysOpenKeepsItsButtonEnabled() {
        Dialog dialog = new Dialog();
        AtomicInteger clicks = new AtomicInteger();
        // a required field was empty: the dialog does not close
        Button save = new Button("Save", event -> clicks.incrementAndGet());
        dialog.getFooter().add(save);
        DialogShortcuts.submitWith(save);
        dialog.open();
        MockVaadin.clientRoundtrip();

        _click(save);
        _click(save);
        assertThat(clicks).hasValue(2);
        assertThat(save.isEnabled()).isTrue();
    }

    @Test
    void aButtonDisabledForTheNextOpeningStaysDisabled() {
        Dialog dialog = new Dialog();
        Button save = new Button("Save", event -> dialog.close());
        dialog.getFooter().add(save);
        DialogShortcuts.submitWith(save);
        dialog.open();
        MockVaadin.clientRoundtrip();

        _click(save);
        assertThat(save.isEnabled()).isFalse();
        closedInTheBrowser(dialog);
        assertThat(save.isEnabled()).isTrue();

        // the dialog is used again, for something that can't be saved yet
        save.setEnabled(false);
        dialog.open();
        MockVaadin.clientRoundtrip();
        assertThat(save.isEnabled()).isFalse();

        // and a button the owner disabled is not enabled by a close either
        dialog.close();
        closedInTheBrowser(dialog);
        assertThat(save.isEnabled()).isFalse();
    }

    /** The browser tells that the closing of the dialog is over. */
    private static void closedInTheBrowser(Dialog dialog) {
        dialog.getElement().getNode().getFeature(ElementListenerMap.class)
                .fireEvent(new DomEvent(dialog.getElement(), "closed", JacksonUtils.createObjectNode()));
    }
}
