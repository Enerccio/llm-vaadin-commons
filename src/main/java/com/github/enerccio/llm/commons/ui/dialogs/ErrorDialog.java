package com.github.enerccio.llm.commons.ui.dialogs;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.traits.*;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.widgets.ScrollPanel;
import com.vaadin.flow.component.ModalityMode;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Hr;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

/** The dialog of an error: the message and the stack trace of its cause. */
@Configurable
@Extendable
public class ErrorDialog {

    @Autowired
    private Localization loc;

    private final String message;
    private final Throwable cause;

    /** A dialog of the message and the cause; a {@code null} message is the message of the cause. */
    public ErrorDialog(String message, Throwable cause) {
        if (message == null)
            message = "";

        this.message = message;
        this.cause = cause;
    }

    /** Opens the dialog with the stack trace. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class))
    public void open() {
        open(true);
    }

    /** Opens the dialog, with the stack trace when {@code showDetails} is true. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "showDetails", type = boolean.class)},
            locals = {@APILocals(name = "dialog", type = Dialog.class),
                    @APILocals(name = "errorIcon", type = Icon.class),
                    @APILocals(name = "stackTrace", type = String.class),
                    @APILocals(name = "scrollPanel", type = ScrollPanel.class),
                    @APILocals(name = "messageText", type = Div.class),
                    @APILocals(name = "close", type = Button.class),
                    @APILocals(name = "buttons", type = HorizontalLayout.class)})
    public void open(boolean showDetails) {
        Dialog dialog = new Dialog();
        dialog.setModality(ModalityMode.STRICT);
        dialog.setWidth(showDetails ? "1024px" : "550px");
        dialog.setHeight(showDetails ? "510px" : "190px");
        dialog.setCloseOnOutsideClick(true);
        dialog.setHeaderTitle(loc.getValue(L.LABEL_APPLICATION_ERROR));

        Icon errorIcon = Solid.CIRCLE_INFO.create();
        errorIcon.setColor("var(--lumo-error-color)");
        errorIcon.setSize("30px");
        errorIcon.addClickListener(event -> dialog.close());
        dialog.getHeader().add(errorIcon);

        String stackTrace = ExceptionUtils.getStackTrace(cause);

        ScrollPanel scrollPanel = new ScrollPanel();
        scrollPanel.setHeight("250px");
        scrollPanel.add(new Div(stackTrace));

        dialog.add(new Hr());
        // plain text node: the message can carry text from outside (provider replies, user input, exception messages)
        Div messageText = new Div(message);
        messageText.addClassNames(CssStyles.TEXT_CENTER, CssStyles.TEXT_BOLD, CssStyles.PRE_WRAP, CssStyles.PADDING_COMPACT);
        dialog.add(messageText);

        if (showDetails) {
            dialog.add(new Hr());
            dialog.add(scrollPanel);
            dialog.add(new Hr());
        }

        Button close = new Button(loc.getValue(L.LABEL_EXIT), event -> dialog.close());
        HorizontalLayout buttons = new HorizontalLayout();
        buttons.setHeight("50px");
        buttons.add(close);
        buttons.setJustifyContentMode(FlexComponent.JustifyContentMode.CENTER);
        dialog.add(buttons);

        dialog.open();
    }
}
