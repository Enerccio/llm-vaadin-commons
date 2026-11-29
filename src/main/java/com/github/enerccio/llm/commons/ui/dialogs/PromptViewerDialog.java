package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.grid.GridVariant;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.tabs.TabSheet;
import com.vaadin.flow.component.textfield.TextArea;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Prompts as a model gets them, read only: a list of items (when the {@link PromptDescriptor} has columns) and the sections of the
 * selected one, each a text in a tab (one section: the text alone). The items come from a supplier and are read again by
 * {@link #refresh()} (from another thread: {@link #refreshFromAnyThread()}), which keeps the selection and changes only the texts that
 * changed, so an answer that grows while the dialog is open does not jump. The footer is the caller's: add the buttons
 * ({@code getFooter().add(...)}).
 *
 * @param <T> an item
 */
public class PromptViewerDialog<T> extends Dialog {

    private final PromptDescriptor<T> descriptor;
    private final Supplier<List<T>> items;
    private final Grid<T> grid = new Grid<>();
    private final List<TextArea> texts = new ArrayList<>();
    private T shown;
    private boolean hasShown;
    // while refresh() puts the items back: setItems clears the selection, which is not a choice of the user
    private boolean reloading;

    /**
     * @param items the items, newest first for a history; for a single prompt, a list of it
     */
    public PromptViewerDialog(PromptDescriptor<T> descriptor, Supplier<List<T>> items) {
        this.descriptor = descriptor;
        this.items = items;
        setHeaderTitle(descriptor.getTitle());
        setModal(true);
        setDraggable(true);
        setResizable(true);
        setWidth("min(70rem, 92vw)");

        VerticalLayout content = new VerticalLayout();
        content.setPadding(false);
        if (!descriptor.getColumns().isEmpty()) {
            grid.addThemeVariants(GridVariant.LUMO_ROW_STRIPES, GridVariant.LUMO_COMPACT);
            for (PromptDescriptor.Column<T> column : descriptor.getColumns()) {
                Grid.Column<T> added = grid.addColumn(item -> Objects.toString(column.value().apply(item), "")).setHeader(column.header());
                if (column.grow()) {
                    added.setFlexGrow(1);
                } else {
                    added.setAutoWidth(true).setFlexGrow(0);
                }
            }
            grid.setHeight("14rem");
            if (descriptor.getEmptyText() != null) {
                grid.setEmptyStateText(descriptor.getEmptyText());
            }
            grid.addSelectionListener(event -> {
                if (!reloading) {
                    show(event.getFirstSelectedItem().orElse(null));
                }
            });
            content.add(grid);
        }

        List<PromptDescriptor.Section<T>> sections = descriptor.getSections();
        for (int i = 0; i < sections.size(); i++) {
            TextArea text = new TextArea();
            text.setReadOnly(true);
            text.setWidthFull();
            text.setHeight(descriptor.getColumns().isEmpty() ? "60vh" : "40vh");
            texts.add(text);
        }
        if (sections.size() == 1) {
            content.add(texts.getFirst());
        } else if (!sections.isEmpty()) {
            TabSheet tabs = new TabSheet();
            tabs.setWidthFull();
            for (int i = 0; i < sections.size(); i++) {
                tabs.add(sections.get(i).name(), texts.get(i));
            }
            tabs.setSelectedIndex(Math.clamp(descriptor.getSelected(), 0, sections.size() - 1));
            content.add(tabs);
        }
        add(content);
        addAttachListener(event -> refresh());
    }

    /** Reads the items again; the selected one stays selected while it is there, else the first is selected. */
    public void refresh() {
        List<T> current = items.get();
        if (descriptor.getColumns().isEmpty()) {
            show(current.isEmpty() ? null : current.getFirst());
            return;
        }
        T selected = grid.getSelectedItems().stream().findFirst().orElse(null);
        reloading = true;
        try {
            grid.setItems(current);
            if (selected == null || !current.contains(selected)) {
                selected = current.isEmpty() ? null : current.getFirst();
            }
            if (selected != null) {
                grid.select(selected);
            }
        } finally {
            reloading = false;
        }
        // the selection may be the same as before and report no change, its texts may still have grown
        show(selected);
    }

    /** {@link #refresh()} from any thread (a request that writes its answer), in the UI of the dialog. */
    public void refreshFromAnyThread() {
        UIUtils.accessComponent(this, this::refresh);
    }

    /** The texts of the sections as they are shown, in the order of the descriptor. */
    List<String> sectionTexts() {
        return texts.stream().map(TextArea::getValue).toList();
    }

    private void show(T item) {
        boolean other = !hasShown || shown != item;
        shown = item;
        hasShown = true;
        List<PromptDescriptor.Section<T>> sections = descriptor.getSections();
        for (int i = 0; i < sections.size(); i++) {
            PromptDescriptor.Section<T> section = sections.get(i);
            if (section.stable() && !other) {
                continue;
            }
            String value = item == null ? "" : Objects.toString(section.text().apply(item), "");
            if (!value.equals(texts.get(i).getValue())) {
                texts.get(i).setValue(value);
            }
        }
    }
}
