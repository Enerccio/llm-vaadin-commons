package com.github.enerccio.llm.commons.ui.shortcuts;

/**
 * Ids of the actions of the application, the keys of the key bindings.
 */
public final class ShortcutActions {

    /** Opens the new turn popover of the editor. */
    public static final String STORY_NEW_TURN = "story.newTurn";
    /** Generates from the new turn popover (while it is open). */
    public static final String STORY_GENERATE = "story.generate";
    /** Stops the generation that runs. */
    public static final String STORY_STOP = "story.stop";
    /** Generates another version of the last part. */
    public static final String STORY_SWIPE = "story.swipe";
    /** Generates the last part again. */
    public static final String STORY_REGENERATE = "story.regenerate";
    /** Opens the editor of the item that is selected, else the most visible one. */
    public static final String STORY_EDIT = "story.edit";
    /** Saves the item that is being edited (works while the cursor is in its editor). */
    public static final String STORY_SAVE_EDIT = "story.saveEdit";

    /** Puts the cursor into the command bar of the editor. */
    public static final String STORY_COMMAND_BAR = "story.commandBar";
    /** Opens the outline and puts the cursor into the search of the branch. */
    public static final String STORY_SEARCH = "story.search";
    /** Makes a note about the text selected in a part. */
    public static final String STORY_ANNOTATE_SELECTION = "story.annotateSelection";
    /** Opens the search and replace of the open document. */
    public static final String STORY_SEARCH_REPLACE = "story.searchReplace";
    /** Shows the next tab of the editor (all sheets in the order of the layout). */
    public static final String DOCK_NEXT_TAB = "dock.nextTab";
    /** Shows the previous tab of the editor. */
    public static final String DOCK_PREVIOUS_TAB = "dock.previousTab";

    /** Copies what is marked in the active pane of the Organise window into the other pane. */
    public static final String ORGANISE_COPY = "organise.copy";
    /** Moves what is marked in the active pane of the Organise window into the other pane. */
    public static final String ORGANISE_MOVE = "organise.move";

    /** Changes the active pane of the Organise window, like Left / Right do. */
    public static final String ORGANISE_SWITCH_PANE = "organise.switchPane";

    /** Makes a folder in the folder of the active pane of the Organise window. */
    public static final String ORGANISE_NEW_FOLDER = "organise.newFolder";
    /** Renames the folder or item under the cursor of the Organise window. */
    public static final String ORGANISE_RENAME = "organise.rename";
    /** Deletes the folder or item under the cursor of the Organise window. */
    public static final String ORGANISE_DELETE = "organise.delete";
    /** Opens the settings of the folder under the cursor of the Organise window. */
    public static final String ORGANISE_FOLDER_SETTINGS = "organise.folderSettings";

    /** Opens the mass change of the model and protocol for the marked items of the Organise window (or the folder of the active pane). */
    public static final String ORGANISE_MODEL_PROTOCOL = "organise.modelProtocol";
    /** Opens the mass change of the language for the marked items of the Organise window (or the folder of the active pane). */
    public static final String ORGANISE_LANGUAGE = "organise.language";
    /** Opens the mass rename of the marked items of the Organise window (or the items of the folder of the active pane). */
    public static final String ORGANISE_MASS_RENAME = "organise.massRename";
    /** Opens the tagging of the marked items of the Organise window (or the items of the folder of the active pane). */
    public static final String ORGANISE_TAG_BOOKS = "organise.tagBooks";
    /** Opens the advanced search in the folder of the active pane of the Organise window. */
    public static final String ORGANISE_SEARCH = "organise.search";
    /** Closes the Organise window and shows the folder of its active pane in the list of items. */
    public static final String ORGANISE_SHOW_IN_LIST = "organise.showInList";

    private ShortcutActions() {
    }
}
