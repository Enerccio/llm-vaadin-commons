package com.github.enerccio.llm.commons.ui.menu;

/**
 * The menus of the application's editor that are filled from the {@link StoryMenuRegistry}.
 */
public enum MenuKind {
    /** The settings (cogs) menu of the editor: acts on the editor. */
    TOOLS,
    /** The menu of an item (the hamburger button of its card): acts on the editor and the card. */
    CARD,
    /** The menu that opens with a right click on the text of an item: acts on the editor and the card. */
    TEXT
}
