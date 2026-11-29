package com.github.enerccio.llm.commons.ui.menu;

import com.github.enerccio.llm.commons.CssStyles;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;

/**
 * What a menu item shows: an optional icon, the text and, pushed to the end, the key combination of its action.
 */
public final class MenuItemContent extends Div {

    private final Span text = new Span();
    private final Span key = new Span();

    /** The content of a menu item with the icon (may be {@code null}). */
    public MenuItemContent(Icon icon) {
        addClassName(CssStyles.MENU_ITEM_CONTENT);
        if (icon != null) {
            add(icon);
        }
        text.addClassName(CssStyles.MENU_ITEM_TEXT);
        key.addClassName(CssStyles.MENU_ITEM_KEY);
        add(text, key);
        key.setVisible(false);
    }

    /** Sets the text and the key combination shown next to it ({@code null} for none). */
    public void set(String label, String keyCombination) {
        text.setText(label);
        key.setText(keyCombination == null ? "" : keyCombination);
        key.setVisible(keyCombination != null);
    }
}
