package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.traits.APIParameter;
import com.github.enerccio.llm.commons.domain.traits.APIReturn;
import com.github.enerccio.llm.commons.domain.traits.Extendable;
import com.github.enerccio.llm.commons.domain.traits.PublicAPI;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.github.enerccio.llm.commons.ui.widgets.DialogFocus;
import com.github.enerccio.llm.commons.ui.widgets.DialogShortcuts;
import com.vaadin.flow.component.Html;
import com.vaadin.flow.component.ModalityMode;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.TextField;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;
import org.springframework.web.util.HtmlUtils;

/** A dialog that asks the user for a text. */
@Configurable(preConstruction = true)
@Extendable
public class TextInputDialog extends Dialog implements LLMInteract {

	@Autowired
	private Localization loc;

	private TextField inputMessage;

	/** Set once the text was handed over: a second Enter (double press, key repeat) queued before the close does nothing. */
	private boolean answered;

	private TextInputDialog(String message, MessageAction yes, boolean showCancel,
                            String inputMessageLabel, boolean messageRequired, String initialValue) {
		setCloseOnEsc(true);
		setCloseOnOutsideClick(true);
		setModality(ModalityMode.STRICT);

		HorizontalLayout hl = new HorizontalLayout();
		hl.setWidthFull();

		Button yesButton = new Button(loc.getValue(L.LABEL_YES), event -> {
			if (answered) {
				return;
			}
			if (messageRequired && StringUtils.isBlank(inputMessage.getValue())) {
				inputMessage.setInvalid(true);
				return;
			}

			answered = true;
			close();
			yes.run(inputMessage.getValue());
		});

		hl.add(yesButton);

		if (showCancel)
			hl.add(new Button(loc.getValue(L.LABEL_CANCEL), event -> close()));

		hl.setJustifyContentMode(FlexComponent.JustifyContentMode.CENTER);

		VerticalLayout vl = new VerticalLayout();
		vl.setSizeFull();
		vl.setPadding(true);
		vl.setSpacing(true);

		Html msg = new Html("<h3 class='" + CssStyles.TEXT_CENTER + "'>" + getMessage(message) + "</h3>");

		inputMessage = new TextField(inputMessageLabel);
		inputMessage.setWidthFull();
		DialogFocus.onOpen(this, inputMessage);
		DialogShortcuts.submitWith(yesButton, inputMessage);
		if (initialValue != null)
			inputMessage.setValue(initialValue);

		vl.add(msg, inputMessage, hl);
		vl.setHorizontalComponentAlignment(FlexComponent.Alignment.CENTER, msg, inputMessage, hl);

		add(vl);
	}
	
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = String.class),
            parameters = {@APIParameter(name = "message", type = String.class)})
	private String getMessage(String message) {
		message = HtmlUtils.htmlEscape(message);
		message = message.replace("\n", "<br/>");

		return message;
	}

	/** Builds a {@link TextInputDialog}. */
	public static class Builder {
		private final String message;
		private final MessageAction yes;
		private MessageAction no;
		private boolean showCancel;
		private String inputMessageLabel;
		private boolean messageRequired = false;
		private String initialValue;

		/** A builder of a dialog with the message; {@code yes} gets the text. */
		public Builder(String message, MessageAction yes) {
			this.message = message;
			this.yes = yes;
		}

		/** Whether the dialog has a Cancel button. */
		public Builder showCancel(boolean showCancel) {
			this.showCancel = showCancel;

			return this;
		}

		/** Sets the label of the text field. */
		public Builder inputMessageLabel(String inputMessageLabel) {
			this.inputMessageLabel = inputMessageLabel;

			return this;
		}

		/** Makes the text required. */
		public Builder messageRequired() {
			messageRequired = true;

			return this;
		}

		/** Sets the text the field starts with. */
		public Builder initialValue(String initialValue) {
			this.initialValue = initialValue;

			return this;
		}

		/** The dialog. */
		public TextInputDialog build() {
			return new TextInputDialog(message, yes, showCancel, inputMessageLabel, messageRequired, initialValue);
		}
	}

	/** Receives the text. */
	@FunctionalInterface
	public interface MessageAction {
		/** Called with the text. */
		void run(String message);
	}
}
