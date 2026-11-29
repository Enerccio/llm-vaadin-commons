package com.github.enerccio.llm.commons.ui.widgets;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.CssStyles;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.popover.Popover;
import com.vaadin.flow.component.textfield.TextArea;

/** A text area with an info icon that opens a popover. */
public class TextAreaPopoverComponent extends TextArea {

    private final Icon infoIcon;
    private final Popover popover;

    /** A text area without a label. */
    public TextAreaPopoverComponent() {
        this(null);
    }

    /** A text area with the label. */
    public TextAreaPopoverComponent(String label) {
        super(label);

        infoIcon = Solid.INFO_CIRCLE.create();
        infoIcon.addClassName(CssStyles.INFO_ICON);

        popover = new Popover();
        popover.setTarget(infoIcon);

        setSuffixComponent(infoIcon);
    }

    /** The info icon. */
    public Icon getInfoIcon() {
        return infoIcon;
    }

    /** The popover of the icon. */
    public Popover getPopover() {
        return popover;
    }

    /** Replaces the content of the popover. */
    public void setPopoverContent(Component content) {
        popover.removeAll();
        if (content != null) {
            popover.add(content);
        }
    }

    /** Adds components to the popover. */
    public void addPopoverContent(Component... components) {
        popover.add(components);
    }
}