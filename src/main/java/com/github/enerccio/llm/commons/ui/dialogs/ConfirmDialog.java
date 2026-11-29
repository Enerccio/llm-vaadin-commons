package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.traits.*;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.vaadin.flow.component.Html;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;
import org.springframework.web.util.HtmlUtils;

/** A dialog that asks the user to confirm: Yes runs one action, No another. */
@Configurable
@Extendable
public class ConfirmDialog extends Dialog implements LLMInteract {

	@Autowired
	private Localization loc;

	private final String message;
	private final Runnable yes;
	private final Runnable no;
	private final boolean showCancel;
	private final String yesLabel;
	private final String noLabel;

	/** Asks to confirm the message; Yes runs {@code yes}, No does nothing. */
	public static void show(String message, Runnable yes) {
		show(message, yes, () -> {});
	}
	
	/** Asks to confirm the message; Yes runs {@code yes}, No runs {@code no}. */
	public static void show(String message, Runnable yes, Runnable no) {
		new ConfirmDialog(message, yes, no, false).create();
	}

	/**
	 * Like {@link #show(String, Runnable, Runnable)}, but gives the dialog, so the caller can close it.
	 */
	public static ConfirmDialog open(String message, Runnable yes, Runnable no) {
		ConfirmDialog dialog = new ConfirmDialog(message, yes, no, false);
		dialog.create();
		return dialog;
	}

	/** Asks to confirm the message, with a Cancel button that closes the dialog when {@code showCancel} is true. */
	public static void show(String message, Runnable yes, Runnable no, boolean showCancel) {
		new ConfirmDialog(message, yes, no, showCancel).create();
	}

	/**
	 * Choice between two actions, buttons are labeled with the given texts instead of yes and no.
	 */
	public static void show(String message, String yesLabel, String noLabel, Runnable yes, Runnable no, boolean showCancel) {
		new ConfirmDialog(message, yes, no, showCancel, yesLabel, noLabel).create();
	}

	private ConfirmDialog(String message, Runnable yes, Runnable no, boolean showCancel) {
		this(message, yes, no, showCancel, null, null);
	}

	private ConfirmDialog(String message, Runnable yes, Runnable no, boolean showCancel, String yesLabel, String noLabel) {
		this.message = message;
		this.yes = yes;
		this.no = no;
		this.showCancel = showCancel;
		this.yesLabel = yesLabel;
		this.noLabel = noLabel;
	}
	
	/** Builds the dialog and opens it. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "hl", type = HorizontalLayout.class),
                    @APILocals(name = "yes", type = Button.class),
                    @APILocals(name = "no", type = Button.class),
                    @APILocals(name = "vl", type = VerticalLayout.class),
                    @APILocals(name = "msg", type = Html.class)})
	public void create() {
		setCloseOnEsc(false);
		setCloseOnOutsideClick(false);
		
		HorizontalLayout hl = new HorizontalLayout();
		hl.setWidthFull();
		
		Button yes = new Button(yesLabel != null ? yesLabel : loc.getValue(L.LABEL_YES), event -> {
			this.yes.run();
			close();
		});
		
		Button no = new Button(noLabel != null ? noLabel : loc.getValue(L.LABEL_NO), event -> {
			this.no.run();
			close();
		});

		hl.add(yes, no);

		if (showCancel)
			hl.add(new Button(loc.getValue(L.LABEL_CANCEL), event -> close()));

		hl.setJustifyContentMode(FlexComponent.JustifyContentMode.CENTER);

		VerticalLayout vl = new VerticalLayout();
		vl.setSizeFull();
		vl.setPadding(true);
		vl.setSpacing(true);

		Html msg = new Html("<h3 class='" + CssStyles.TEXT_CENTER + "'>" + getMessage(message) + "</h3>");

		vl.add(msg);
		vl.add(hl);
		vl.setHorizontalComponentAlignment(FlexComponent.Alignment.CENTER, msg);
		vl.setHorizontalComponentAlignment(FlexComponent.Alignment.CENTER, hl);

		add(vl);
		open();
	}

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = String.class),
            parameters = {@APIParameter(name = "message", type = String.class)})
	private String getMessage(String message) {
		message = HtmlUtils.htmlEscape(message);
		message = message.replace("\n", "<br/>");

		return message;
	}
}
