package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.domain.service.TrashService.TrashItem;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.github.enerccio.llm.commons.test.entities.TestCard;
import com.github.enerccio.llm.commons.test.entities.TestCardService;
import com.github.enerccio.llm.commons.test.entities.TestShelf;
import com.github.enerccio.llm.commons.test.entities.TestShelfService;
import com.github.enerccio.llm.commons.test.entities.TestTrashPolicy;
import com.github.mvysny.kaributesting.v10.GridKt;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.grid.Grid;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static com.github.mvysny.kaributesting.v10.LocatorJ._click;
import static com.github.mvysny.kaributesting.v10.LocatorJ._find;
import static com.github.mvysny.kaributesting.v10.LocatorJ._get;
import static com.github.mvysny.kaributesting.v10.LocatorJ._setValue;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link TrashGrid} on the server (Karibu), on the test shelves and cards: it lists the user's deleted objects and filters them
 * by type, restores the selection after the question, explains a refused restore, and deletes for good only what the policy
 * allows.
 */
class TrashGridTest extends PlatformUITestBase {

    @Autowired
    private Localization loc;

    @Autowired
    private TestShelfService shelves;

    @Autowired
    private TestCardService cards;

    @Autowired
    private TestTrashPolicy policy;

    private TestShelf shelf;
    private TestCard card;

    @BeforeEach
    void setUp() throws Exception {
        policy.reset();
        login();
        TestShelf s = new TestShelf();
        s.setName(uniqueName("shelf"));
        shelf = shelves.save(s);
        TestCard c = new TestCard();
        c.setName(uniqueName("card"));
        c.setShelf(shelf);
        card = cards.save(c);
        shelves.delete(shelves.find(shelf.getId()), false);
    }

    @SuppressWarnings("unchecked")
    private Grid<TrashItem> grid() {
        return _get(Grid.class);
    }

    private TrashGrid open() throws Exception {
        TrashGrid trash = new TrashGrid(false).create();
        UI.getCurrent().add(trash);
        return trash;
    }

    private static List<TrashItem> rows(Grid<TrashItem> grid) {
        return IntStream.range(0, GridKt._size(grid)).mapToObj(i -> GridKt._get(grid, i)).toList();
    }

    private TrashItem row(String label) {
        return rows(grid()).stream().filter(item -> label.equals(item.label())).findFirst().orElseThrow();
    }

    @Test
    void itListsTheDeletedObjectsAndFiltersByType() throws Exception {
        open();

        assertThat(rows(grid())).extracting(TrashItem::label).contains(shelf.getName(), card.getName());

        _setValue(_get(com.vaadin.flow.component.combobox.ComboBox.class, spec -> spec.withLabel(loc.getValue(L.LABEL_TYPE))), TestShelf.class);
        assertThat(rows(grid())).extracting(TrashItem::label).contains(shelf.getName()).doesNotContain(card.getName());
    }

    @Test
    void aRestoreAsksAndBringsTheSelectionBack() throws Exception {
        TrashGrid trash = open();
        AtomicInteger restored = new AtomicInteger();
        trash.addRestoreListener(restored::incrementAndGet);
        Button restore = button(loc.getValue(L.LABEL_RESTORE_SELECTED));
        assertThat(restore.isEnabled()).as("nothing selected").isFalse();

        grid().select(row(shelf.getName()));
        grid().select(row(card.getName()));
        _click(restore);
        assertThat(shelves.findForUser(shelf.getUuid())).as("not before the answer").isNull();
        _click(button(loc.getValue(L.LABEL_YES)));

        assertThat(shelves.findForUser(shelf.getUuid())).isNotNull();
        assertThat(cards.findForUser(card.getUuid())).isNotNull();
        assertThat(restored).hasValue(1);
        assertThat(notifications()).contains(String.format(loc.getValue(L.MSG_RESTORED), 2));
        assertThat(rows(grid())).extracting(TrashItem::label).doesNotContain(shelf.getName(), card.getName());
    }

    @Test
    void aRefusedRestoreSaysWhy() throws Exception {
        open();

        grid().select(row(card.getName()));
        _click(button(loc.getValue(L.LABEL_RESTORE_SELECTED)));
        _click(button(loc.getValue(L.LABEL_YES)));

        assertThat(cards.findForUser(card.getUuid())).isNull();
        List<String> texts = new ArrayList<>();
        _find(com.vaadin.flow.component.html.Span.class).forEach(span -> texts.add(span.getText()));
        assertThat(texts).contains(loc.getValue(L.MSG_RESTORE_BLOCKED));
        assertThat(texts).anyMatch(text -> text.contains(card.getName()) && text.contains(shelf.getName()));
    }

    @Test
    void aDeleteForGoodAsksFirst() throws Exception {
        open();
        Button delete = button(loc.getValue(L.LABEL_DELETE_PERMANENTLY));

        grid().select(row(shelf.getName()));
        assertThat(delete.isEnabled()).isTrue();
        _click(delete);
        _click(button(loc.getValue(L.LABEL_YES)));

        assertThat(rows(grid())).extracting(TrashItem::label).doesNotContain(shelf.getName(), card.getName());
        assertThat(policy.after).as("the policy heard of it").hasSize(1);
    }
}
