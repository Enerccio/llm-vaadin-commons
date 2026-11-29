package com.github.enerccio.llm.commons.ui.dialogs;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * What a {@link PromptViewerDialog} shows and how its parts are named: the title, the columns of the list of items (none: one item, no list)
 * and the sections of the selected item (the request, the reasoning, the answer...), each a read-only text. The texts are given in the
 * language of the session, so make the descriptor when the dialog is opened.
 *
 * <pre>{@code
 * PromptDescriptor<Entry> descriptor = PromptDescriptor.<Entry>titled(T.localized(PROMPT_HISTORY))
 *         .column(T.localized(DATE), entry -> dates.format(entry.startedAt()))
 *         .growColumn(T.localized(MODEL), Entry::model)
 *         .stableSection(T.localized(REQUEST), entry -> format(entry.messages()))
 *         .section(T.localized(RESPONSE), Entry::answerText)
 *         .selected(1)
 *         .emptyText(T.localized(NO_REQUESTS_YET));
 * }</pre>
 *
 * @param <T> an item: a request, a prompt
 */
public final class PromptDescriptor<T> {

    /**
     * A column of the list.
     *
     * @param grow whether it takes the room that is left (the others are as wide as their content)
     */
    public record Column<T>(String header, Function<T, String> value, boolean grow) {
    }

    /**
     * A section of the selected item.
     *
     * @param stable whether its text never changes for an item: it is then made once when the item is shown, not at every refresh
     *               (for a text that is costly to make, like an unpacked request)
     */
    public record Section<T>(String name, Function<T, String> text, boolean stable) {
    }

    private final String title;
    private final List<Column<T>> columns = new ArrayList<>();
    private final List<Section<T>> sections = new ArrayList<>();
    private int selected;
    private String emptyText;

    private PromptDescriptor(String title) {
        this.title = title;
    }

    /** A descriptor with the title. */
    public static <T> PromptDescriptor<T> titled(String title) {
        return new PromptDescriptor<>(title);
    }

    /** Adds a column as wide as its content. */
    public PromptDescriptor<T> column(String header, Function<T, String> value) {
        columns.add(new Column<>(header, value, false));
        return this;
    }

    /** Adds a column that takes the room that is left. */
    public PromptDescriptor<T> growColumn(String header, Function<T, String> value) {
        columns.add(new Column<>(header, value, true));
        return this;
    }

    /** Adds a section whose text is made at every refresh. */
    public PromptDescriptor<T> section(String name, Function<T, String> text) {
        sections.add(new Section<>(name, text, false));
        return this;
    }

    /** Adds a section whose text is made once when the item is shown. */
    public PromptDescriptor<T> stableSection(String name, Function<T, String> text) {
        sections.add(new Section<>(name, text, true));
        return this;
    }

    /** The section that is open first (0 by default). */
    public PromptDescriptor<T> selected(int index) {
        this.selected = index;
        return this;
    }

    /** What the list says while it has no items. */
    public PromptDescriptor<T> emptyText(String emptyText) {
        this.emptyText = emptyText;
        return this;
    }

    /** The title of the dialog. */
    public String getTitle() {
        return title;
    }

    /** The columns of the list. */
    public List<Column<T>> getColumns() {
        return List.copyOf(columns);
    }

    /** The sections of the selected item. */
    public List<Section<T>> getSections() {
        return List.copyOf(sections);
    }

    /** The index of the item selected when the dialog opens. */
    public int getSelected() {
        return selected;
    }

    /** The text shown when there are no items. */
    public String getEmptyText() {
        return emptyText;
    }
}
