package com.github.enerccio.llm.commons.domain.service.manual;

/**
 * One searchable part of a manual page: the text under a second or third level heading (the text before the first
 * heading is the introduction, its heading is the page title and its anchor empty).
 *
 * @param pagePath  path of the page in the manual, e.g. {@code models/adding-a-model.md}
 * @param pageTitle title of the page
 * @param heading   heading of the section, {@code Parent > Child} for a third level one
 * @param anchor    anchor of the heading in the page, empty for the introduction
 * @param text      Markdown of the section without its heading, pictures removed
 * @param language  the code of the language the text is in, see {@link ManualPage#language()}
 */
public record ManualSection(String pagePath, String pageTitle, String heading, String anchor, String text, String language) {

    /** A section; a blank language is English. */
    public ManualSection {
        language = language == null || language.isBlank() ? ManualPage.ENGLISH : language;
    }

    /** A section of an English page. */
    public ManualSection(String pagePath, String pageTitle, String heading, String anchor, String text) {
        this(pagePath, pageTitle, heading, anchor, text, ManualPage.ENGLISH);
    }

    /** Link to the section as the pages themselves write it: {@code models/adding-a-model.md#limits}. */
    public String link() {
        return anchor.isEmpty() ? pagePath : pagePath + "#" + anchor;
    }

    /** The address of the section in the published manual, see {@link ManualPage#url(String, String)}. */
    public String url() {
        return ManualPage.url(pagePath, anchor, language);
    }
}
