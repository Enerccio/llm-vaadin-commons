package com.github.enerccio.llm.commons.domain.service.manual;

/**
 * Where the help assistant's model reads the user's objects, see {@link BookHelpTools}. Only used when the user
 * allowed it. What it returns is sent to the AI that answers: folder names, titles, descriptions and the settings of the
 * objects, never their content.
 */
public interface BookDataSource {

    /**
     * A folder as Markdown: its description, its subfolders (with the number of objects beneath each) and its objects.
     *
     * @param path names from the top, separated by {@code /}; blank for the top level
     * @throws IllegalArgumentException when there is no such folder; the message names the folders that are there
     */
    String listFolder(String path) throws Exception;

    /**
     * The objects whose title or description, or whose content, has all the words of the query, as Markdown.
     * The text found is not returned, only where it was found.
     *
     * @param folder where to look (with the folders below it), blank for everywhere
     * @throws IllegalArgumentException when there is no such folder
     */
    String searchBooks(String query, String folder) throws Exception;

    /**
     * The settings an object uses and where each comes from (the object, a folder, the user settings, the built-in
     * default), as Markdown.
     *
     * @param book the id of the object as the other functions print it, or its title, or {@code Folder/Sub/Title}
     * @throws IllegalArgumentException when there is no such object, or the title names several; the message lists them
     */
    String bookSettings(String book) throws Exception;
}
