package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.test.ComponentTree;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.Text;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.tabs.Tab;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link HTabSheet}: the content of the selected tab is shown and the others are switched off, a custom content shows with no
 * tab selected, removing a tab takes its content, the header and the footer of the tabs column, and the selection event.
 */
class HTabSheetTest extends PlatformUITestBase {

    private HTabSheet sheet;
    private Div one;
    private Div two;

    @BeforeEach
    void setUp() {
        sheet = new HTabSheet();
        UI.getCurrent().add(sheet);
        one = new Div("one");
        two = new Div("two");
    }

    private boolean shown(Component content) {
        return ComponentTree.all(sheet).anyMatch(c -> c == content);
    }

    @Test
    void theFirstTabIsSelectedAndShown() {
        Tab first = sheet.add("One", one);
        sheet.add("Two", two);

        assertThat(sheet.getTabCount()).isEqualTo(2);
        assertThat(sheet.getSelectedTab()).isSameAs(first);
        assertThat(shown(one)).isTrue();
        assertThat(shown(two)).isFalse();
        assertThat(sheet.getComponent(first)).isSameAs(one);
        assertThat(sheet.getTab(two)).isSameAs(sheet.getTabAt(1));
    }

    @Test
    void selectingATabSwapsTheContentAndSwitchesTheOtherOff() {
        sheet.add("One", one);
        Tab second = sheet.add("Two", two);
        List<Integer> selected = new ArrayList<>();
        sheet.addSelectedChangeListener(e -> selected.add(sheet.getSelectedIndex()));

        sheet.setSelectedTab(second);

        assertThat(shown(two)).isTrue();
        assertThat(shown(one)).isFalse();
        assertThat(one.getElement().getNode().isEnabledSelf()).isFalse();
        assertThat(two.getElement().getNode().isEnabledSelf()).isTrue();
        assertThat(selected).containsExactly(1);

        sheet.setSelectedIndex(0);
        assertThat(shown(one)).isTrue();
        assertThat(one.getElement().getNode().isEnabledSelf()).isTrue();
    }

    @Test
    void aTabAddedAtAPosition() {
        sheet.add("One", one);
        Tab before = sheet.add(new Tab("Zero"), two, 0);

        assertThat(sheet.getIndexOf(before)).isZero();
        assertThat(sheet.getTabAt(1).getLabel()).isEqualTo("One");
    }

    @Test
    void aCustomContentShowsWithNoTabSelected() {
        sheet.add("One", one);
        Span custom = new Span("custom");

        sheet.setCustomContent(custom);

        assertThat(sheet.getSelectedTab()).isNull();
        assertThat(shown(custom)).isTrue();
        assertThat(shown(one)).isFalse();
    }

    @Test
    void removingATabTakesItsContent() {
        Tab first = sheet.add("One", one);
        sheet.add("Two", two);

        sheet.remove(first);

        assertThat(sheet.getTabCount()).isEqualTo(1);
        assertThat(sheet.getTab(one)).isNull();
        assertThat(shown(one)).isFalse();
        assertThat(shown(two)).as("the next tab is shown").isTrue();

        sheet.remove(two);
        assertThat(sheet.getTabCount()).isZero();
        assertThat(shown(two)).isFalse();
    }

    @Test
    void removeAllEmptiesIt() {
        sheet.add("One", one);
        sheet.add("Two", two);

        sheet.removeAll();

        assertThat(sheet.getTabCount()).isZero();
        assertThat(shown(one)).isFalse();
    }

    @Test
    void aTextIsNoContent() {
        assertThatThrownBy(() -> sheet.add("Text", new Text("plain"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sheet.add(new Tab("Nothing"), null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void theHeaderAndTheFooterAreReplaced() {
        Span header = new Span("header");
        Span footer = new Span("footer");
        sheet.setHeaderComponent(header);
        sheet.setFooterComponent(footer);
        assertThat(shown(header)).isTrue();
        assertThat(shown(footer)).isTrue();

        Span other = new Span("other header");
        sheet.setHeaderComponent(other);
        sheet.setFooterComponent(null);

        assertThat(shown(header)).isFalse();
        assertThat(shown(other)).isTrue();
        assertThat(shown(footer)).isFalse();
        assertThat(sheet.getHeaderComponent()).isSameAs(other);
        assertThat(sheet.getFooterComponent()).isNull();
    }
}
