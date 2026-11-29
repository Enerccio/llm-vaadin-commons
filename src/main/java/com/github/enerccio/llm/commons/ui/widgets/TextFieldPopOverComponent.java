package com.github.enerccio.llm.commons.ui.widgets;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.CssStyles;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.popover.Popover;
import com.vaadin.flow.component.textfield.TextField;

/** A text field with an info icon that opens a popover. */
public class TextFieldPopOverComponent extends TextField {

    private final Icon infoIcon;
    private final Popover popover;

    /** A text field without a label. */
    public TextFieldPopOverComponent() {
        this(null);
    }

    /** A text field with the label. */
    public TextFieldPopOverComponent(String label) {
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