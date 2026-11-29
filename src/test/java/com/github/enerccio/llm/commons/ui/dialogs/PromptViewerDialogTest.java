package com.github.enerccio.llm.commons.ui.dialogs;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.grid.Grid;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The prompt dialog shows the sections its descriptor names, keeps the selection over a refresh and makes a stable section once per item.
 */
class PromptViewerDialogTest {

    static final class Entry {
        final String request;
        String answer;

        Entry(String request, String answer) {
            this.request = request;
            this.answer = answer;
        }
    }

    private static Stream<Component> tree(Component component) {
        return Stream.concat(Stream.of(component), component.getChildren().flatMap(PromptViewerDialogTest::tree));
    }

    @Test
    void aHistoryKeepsItsSelectionAndUpdatesTheGrowingAnswer() {
        Entry old = new Entry("first", "done");
        Entry running = new Entry("second", "par");
        List<Entry> entries = new ArrayList<>(List.of(running, old));
        AtomicInteger made = new AtomicInteger();
        PromptDescriptor<Entry> descriptor = PromptDescriptor.<Entry>titled("History")
                .growColumn("Request", e -> e.request)
                .stableSection("Request", e -> {
                    made.incrementAndGet();
                    return "[user] " + e.request;
                })
                .section("Response", e -> e.answer)
                .selected(1);
        PromptViewerDialog<Entry> dialog = new PromptViewerDialog<>(descriptor, () -> entries);
        dialog.refresh();
        assertThat(dialog.sectionTexts()).containsExactly("[user] second", "par");

        running.answer = "partial answer";
        dialog.refresh();
        assertThat(dialog.sectionTexts()).containsExactly("[user] second", "partial answer");
        assertThat(made).as("the stable section is made once for the item").hasValue(1);

        @SuppressWarnings("unchecked")
        Grid<Entry> grid = tree(dialog).filter(Grid.class::isInstance).map(c -> (Grid<Entry>) c).findFirst().orElseThrow();
        grid.select(old);
        entries.addFirst(new Entry("third", ""));
        dialog.refresh();
        assertThat(grid.getSelectedItems()).containsExactly(old);
        assertThat(dialog.sectionTexts()).containsExactly("[user] first", "done");
    }

    @Test
    void aSinglePromptWithOneSectionIsTheTextAlone() {
        PromptDescriptor<String> descriptor = PromptDescriptor.<String>titled("Send this prompt?").section("Prompt", s -> s);
        PromptViewerDialog<String> dialog = new PromptViewerDialog<>(descriptor, () -> List.of("[system] be brief"));
        dialog.refresh();
        assertThat(tree(dialog).anyMatch(Grid.class::isInstance)).isFalse();
        assertThat(dialog.sectionTexts()).containsExactly("[system] be brief");
    }
}
