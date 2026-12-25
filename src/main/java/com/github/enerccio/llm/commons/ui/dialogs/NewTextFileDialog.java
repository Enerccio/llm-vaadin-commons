package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.traits.APILocals;
import com.github.enerccio.llm.commons.domain.traits.APIReturn;
import com.github.enerccio.llm.commons.domain.traits.Extendable;
import com.github.enerccio.llm.commons.domain.traits.PublicAPI;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.github.enerccio.llm.commons.ui.widgets.DialogFocus;
import com.github.enerccio.llm.commons.ui.widgets.DialogShortcuts;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

/**
 * Asks for the name and the content of a new text file. The dialog closes only when the file was made (or on Cancel): a
 * refusal is shown in it and what was typed stays.
 */
@Configurable(preConstruction = true)
@Extendable
public class NewTextFileDialog extends Dialog implements LLMInteract {

    /** Makes the file. */
    @FunctionalInterface
    public interface Creator {

        /**
         * @param name    the name as it was typed, trimmed, never blank; it may have folders ({@code notes/plot.md})
         * @param content the text of the file, may be empty
         * @return why the file was not made, in words for the user; null when it was
         */
        String create(String name, String content);
    }

    @Autowired
    private Localization loc;

    private final Creator creator;

    private final TextField nameField;
    private final TextArea contentField;
    private final Span problem;
    private final Button saveButton;

    /**
     * @param folder  the folder the file goes to, shown to the user
     * @param creator makes the file when the user saves
     */
    public NewTextFileDialog(String folder, Creator creator) {
        this.creator = creator;
        setHeaderTitle(loc.getValue(L.LABEL_NEW_TEXT_FILE));
        setWidth("min(800px, 95vw)");
        setHeight("min(640px, 90vh)");
        // the typed text is lost only by Cancel
        setCloseOnEsc(false);
        setCloseOnOutsideClick(false);

        nameField = new TextField(loc.getValue(L.LABEL_FILE_NAME));
        nameField.setWidthFull();
        nameField.setRequiredIndicatorVisible(true);
        nameField.setHelperText(String.format(loc.getValue(L.MSG_NEW_TEXT_FILE_HINT), folder));
        contentField = new TextArea(loc.getValue(L.LABEL_CONTENT));
        contentField.setWidthFull();
        contentField.setMinHeight("120px");
        problem = new Span();
        problem.addClassNames(CssStyles.TEXT_ERROR, CssStyles.WRAP_ANYWHERE);
        problem.getElement().setAttribute("role", "alert");

        VerticalLayout layout = new VerticalLayout(nameField, problem, contentField);
        layout.setSizeFull();
        layout.setPadding(false);
        layout.expand(contentField);
        add(layout);

        saveButton = new Button(loc.getValue(L.LABEL_SAVE), _ -> save());
        saveButton.setThemeName("primary");
        getFooter().add(new Button(loc.getValue(L.LABEL_CANCEL), _ -> close()), saveButton);
        DialogFocus.onOpen(this, nameField);
        DialogShortcuts.submitWith(saveButton, nameField, contentField);
        UIUtils.fitPhone(this, true);
    }

    @PublicAPI(from = "1.1.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "refused", type = String.class)})
    private void save() {
        problem.setText("");
        if (StringUtils.isBlank(nameField.getValue())) {
            nameField.setInvalid(true);
            nameField.focus();
            return;
        }
        String refused = creator.create(nameField.getValue().strip(), contentField.getValue());
        if (refused == null) {
            close();
        } else {
            problem.setText(refused);
        }
    }

    // for the tests

    @PublicAPI(from = "1.1.0",
            returns = @APIReturn(type = TextField.class))
    public TextField getNameField() {
        return nameField;
    }

    @PublicAPI(from = "1.1.0",
            returns = @APIReturn(type = TextArea.class))
    public TextArea getContentField() {
        return contentField;
    }

    @PublicAPI(from = "1.1.0",
            returns = @APIReturn(type = Button.class))
    public Button getSaveButton() {
        return saveButton;
    }

    /** What the dialog says about the last save that was refused, empty when there is nothing. */
    @PublicAPI(from = "1.1.0",
            returns = @APIReturn(type = String.class))
    public String getProblem() {
        return problem.getText();
    }
}
