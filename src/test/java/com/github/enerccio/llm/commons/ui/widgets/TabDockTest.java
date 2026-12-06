package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.dnd.DragStartEvent;
import com.vaadin.flow.component.dnd.DropEvent;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.splitlayout.SplitLayout;
import com.vaadin.flow.component.tabs.Tab;
import com.vaadin.flow.component.tabs.TabSheet;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link TabDock}: the layout of the sheets and columns, the drag and drop of the tabs and of the sheets, the sizes, the
 * selection, disabled tabs, minimizing to the bar, maximizing a tab and closing.
 */
class TabDockTest extends PlatformTestBase {

    // UI.setCurrent keeps a weak reference only
    private UI ui;

    @BeforeEach
    void currentUI() {
        ui = new UI();
        UI.setCurrent(ui);
    }

    @AfterEach
    void noCurrentUI() {
        UI.setCurrent(null);
        ui = null;
    }

    private static JsonObject json(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    /**
     * A layout of one column, every argument is the tabs of a sheet: {@code "\"a\",\"b\""}.
     */
    private static JsonObject layout(String... groups) {
        return columns(groups);
    }

    /**
     * A layout of columns, every column is an array of sheets: {@code {"a","b"}, {"c"}} is a column with the sheets a, b and a
     * column with the sheet c. Written as one string per sheet, a {@code null} starts the next column.
     */
    private static JsonObject columns(String... groupsAndSeparators) {
        StringBuilder text = new StringBuilder("{\"columns\":[{\"groups\":[");
        boolean first = true;
        for (String group : groupsAndSeparators) {
            if (group == null) {
                text.append("]},{\"groups\":[");
                first = true;
                continue;
            }
            text.append(first ? "" : ",").append("{\"tabs\":[").append(group).append("]}");
            first = false;
        }
        return json(text.append("]}]}").toString());
    }

    /**
     * Everything under the component, in the order it is shown.
     */
    private static List<Component> descendants(Component root) {
        List<Component> all = new java.util.ArrayList<>();
        root.getChildren().forEach(child -> {
            all.add(child);
            all.addAll(descendants(child));
        });
        return all;
    }

    private static <T extends Component> List<T> descendants(Component root, Class<T> type) {
        return descendants(root).stream().filter(type::isInstance).map(type::cast).collect(Collectors.toList());
    }

    private static List<Div> divs(TabDock dock, String className) {
        return descendants(dock, Div.class).stream().filter(div -> div.getClassNames().contains(className))
                .collect(Collectors.toList());
    }

    private static List<Div> columnBoxes(TabDock dock) {
        return divs(dock, CssStyles.TAB_DOCK_COLUMN);
    }

    private static List<TabSheet> sheets(TabDock dock) {
        return descendants(dock, TabSheet.class);
    }

    /**
     * The strips for a new sheet of all columns, in order.
     */
    private static List<Div> zones(TabDock dock) {
        return divs(dock, CssStyles.TAB_DOCK_ZONE).stream()
                .filter(div -> !div.getClassNames().contains(CssStyles.TAB_DOCK_SIDE_ZONE)).collect(Collectors.toList());
    }

    /**
     * The strips for a new column.
     */
    private static List<Div> sideZones(TabDock dock) {
        return divs(dock, CssStyles.TAB_DOCK_SIDE_ZONE);
    }

    private static void dragEnd(SplitLayout split, double position) {
        // the browser reports the sizes of the two sides, the split layout works out its position from them
        ComponentUtil.fireEvent(split, new SplitLayout.SplitterDragEndEvent(split, true, position + "%", (100 - position) + "%"));
    }

    private static List<String> captions(TabSheet sheet) {
        List<String> captions = new java.util.ArrayList<>();
        for (int i = 0; i < sheet.getTabCount(); i++) {
            captions.add(sheet.getTabAt(i).getLabel());
        }
        return captions;
    }

    private TabDock dock(String... ids) {
        TabDock dock = new TabDock();
        for (String id : ids) {
            dock.add(id, id.toUpperCase(), new Div());
        }
        // the drag and drop events need the UI
        ui.add(dock);
        return dock;
    }

    private static void drag(Tab tab) {
        ComponentUtil.fireEvent(tab, new DragStartEvent<>(tab, true));
    }

    private static <T extends Component> void drop(T target) {
        ComponentUtil.fireEvent(target, new DropEvent<>(target, true, "move"));
    }

    private static Tab tab(TabDock dock, String caption) {
        return sheets(dock).stream().flatMap(sheet -> {
            List<Tab> tabs = new java.util.ArrayList<>();
            for (int i = 0; i < sheet.getTabCount(); i++) {
                tabs.add(sheet.getTabAt(i));
            }
            return tabs.stream();
        }).filter(tab -> caption.equals(tab.getLabel())).findFirst().orElseThrow();
    }

    @Test
    void tabsStartInOneSheet() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");

        assertThat(sheets(dock)).hasSize(1);
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B", "C");
        assertThat(dock.getLayout()).isEqualTo(layout("\"a\",\"b\",\"c\""));
    }

    @Test
    void selectRelativeGoesThroughTheSheetsInTheOrderOfTheLayoutAndRoundAgain() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c", "d");
        dock.setLayout(columns("\"a\",\"b\"", null, "\"c\"", "\"d\""));
        List<TabSheet> shown = sheets(dock);

        // nothing shown yet by a call: on from the tab on the screen (A)
        assertThat(dock.selectRelative(1)).isTrue();
        assertThat(shown.get(0).getSelectedTab().getLabel()).isEqualTo("B");
        dock.selectRelative(1);
        assertThat(shown.get(1).getSelectedTab().getLabel()).isEqualTo("C");
        dock.selectRelative(1);
        assertThat(shown.get(2).getSelectedTab().getLabel()).isEqualTo("D");
        dock.selectRelative(1);
        assertThat(shown.get(0).getSelectedTab().getLabel()).isEqualTo("A");
        dock.selectRelative(-1);
        assertThat(shown.get(2).getSelectedTab().getLabel()).isEqualTo("D");
        dock.selectRelative(-1);
        assertThat(shown.get(1).getSelectedTab().getLabel()).isEqualTo("C");
    }

    @Test
    void selectRelativeContinuesFromTheTabTheUserClickedAndSkipsDisabledOnes() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        TabSheet sheet = sheets(dock).get(0);

        sheet.setSelectedTab(sheet.getTabAt(1));
        dock.setTabsEnabled(false, "c");
        dock.selectRelative(1);
        assertThat(sheet.getSelectedTab().getLabel()).isEqualTo("C");
        dock.selectRelative(1);
        assertThat(sheet.getSelectedTab().getLabel()).isEqualTo("C");
    }

    @Test
    void layoutSplitsTheTabsAndKeepsTheOnesItDoesNotKnow() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");

        dock.setLayout(layout("\"c\"", "\"b\",\"a\""));

        assertThat(sheets(dock)).hasSize(2);
        assertThat(captions(sheets(dock).get(0))).containsExactly("C");
        assertThat(captions(sheets(dock).get(1))).containsExactly("B", "A");

        dock.add("d", "D", new Div());
        assertThat(captions(sheets(dock).get(0))).containsExactly("C", "D");
        assertThat(dock.getLayout()).isEqualTo(layout("\"c\",\"d\"", "\"b\",\"a\""));
    }

    @Test
    void tabsAddedLaterFindTheirPlaceInTheLayout() throws Exception {
        login();
        TabDock dock = new TabDock();
        dock.setLayout(layout("\"a\"", "\"plugin\"", "\"b\""));
        dock.add("a", "A", new Div());
        dock.add("b", "B", new Div());

        assertThat(sheets(dock)).hasSize(2);

        Div content = new Div();
        dock.add("plugin", "PLUGIN", content);
        assertThat(sheets(dock)).hasSize(3);
        assertThat(captions(sheets(dock).get(1))).containsExactly("PLUGIN");

        dock.remove(content);
        assertThat(sheets(dock)).hasSize(2);
        // the place is kept for when the extension is back
        assertThat(dock.getLayout()).isEqualTo(layout("\"a\"", "\"plugin\"", "\"b\""));
    }

    @Test
    void droppingOnAStripDetachesTheTab() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        int[] changes = {0};
        dock.setOnLayoutChange(() -> changes[0]++);

        drag(tab(dock, "B"));
        assertThat(dock.getClassNames()).contains(CssStyles.TAB_DOCK_DRAGGING);
        List<Div> strips = zones(dock);
        assertThat(strips).hasSize(2);
        drop(strips.get(1));

        assertThat(dock.getClassNames()).doesNotContain(CssStyles.TAB_DOCK_DRAGGING);
        assertThat(dock.getLayout()).isEqualTo(layout("\"a\"", "\"b\""));
        assertThat(sheets(dock)).hasSize(2);
        assertThat(captions(sheets(dock).get(0))).containsExactly("A");
        assertThat(captions(sheets(dock).get(1))).containsExactly("B");
        assertThat(changes[0]).isEqualTo(1);
    }

    @Test
    void droppingOnTheTopStripPutsTheSheetFirst() throws Exception {
        login();
        TabDock dock = dock("a", "b");

        drag(tab(dock, "B"));
        drop(zones(dock).get(0));

        assertThat(dock.getLayout()).isEqualTo(layout("\"b\"", "\"a\""));
    }

    @Test
    void droppingOnASheetJoinsItAndTheEmptySheetIsGone() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.setLayout(layout("\"a\"", "\"b\""));
        int[] changes = {0};
        dock.setOnLayoutChange(() -> changes[0]++);

        drag(tab(dock, "B"));
        drop(sheets(dock).get(0));

        assertThat(sheets(dock)).hasSize(1);
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B");
        assertThat(sheets(dock).get(0).getSelectedTab().getLabel()).isEqualTo("B");
        assertThat(dock.getLayout()).isEqualTo(layout("\"a\",\"b\""));
        assertThat(changes[0]).isEqualTo(1);
    }

    @Test
    void droppingOnATabInsertsBeforeIt() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");

        drag(tab(dock, "C"));
        drop(tab(dock, "A"));

        assertThat(captions(sheets(dock).get(0))).containsExactly("C", "A", "B");
        assertThat(dock.getLayout()).isEqualTo(layout("\"c\",\"a\",\"b\""));
    }

    @Test
    void aDropOnATabIsNotHandledAgainBySheet() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.setLayout(layout("\"a\",\"b\"", "\"c\""));

        drag(tab(dock, "C"));
        // the tab and then the sheet get the same drop
        drop(tab(dock, "A"));
        drop(sheets(dock).get(0));

        assertThat(dock.getLayout()).isEqualTo(layout("\"c\",\"a\",\"b\""));
    }

    @Test
    void droppingBackWhereItWasChangesNothing() throws Exception {
        login();
        TabDock dock = dock("a");
        int[] changes = {0};
        dock.setOnLayoutChange(() -> changes[0]++);

        drag(tab(dock, "A"));
        drop(zones(dock).get(0));

        assertThat(sheets(dock)).hasSize(1);
        assertThat(changes[0]).isZero();
    }

    @Test
    void aDropWithoutADragIsIgnored() throws Exception {
        login();
        TabDock dock = dock("a", "b");

        drop(zones(dock).get(0));

        assertThat(dock.getLayout()).isEqualTo(layout("\"a\",\"b\""));
    }

    @Test
    void aDockThatIsNotDetachableKeepsOneSheet() throws Exception {
        login();
        TabDock dock = new TabDock(false);
        dock.add("a", "A", new Div());
        dock.add("b", "B", new Div());
        dock.setLayout(layout("\"a\"", "\"b\""));

        assertThat(sheets(dock)).hasSize(1);
        assertThat(zones(dock)).isEmpty();
    }

    @Test
    void selectedTabsAreRestoredEvenForTabsThatComeLater() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.setLayout(layout("\"a\"", "\"b\",\"c\""));
        sheets(dock).get(1).setSelectedTab(tab(dock, "B"));

        dock.restoreState(json("{\"selected\":[\"a\",\"c\"]}"));
        assertThat(sheets(dock).get(1).getSelectedTab().getLabel()).isEqualTo("B");

        dock.add("c", "C", new Div());
        assertThat(sheets(dock).get(1).getSelectedTab().getLabel()).isEqualTo("C");
        assertThat(dock.storeState()).isEqualTo(json("{\"selected\":[\"a\",\"c\"]}"));
    }

    @Test
    void userSelectionIsReportedAsStateChange() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        int[] changes = {0};
        dock.setOnStateChange(() -> changes[0]++);
        int before = changes[0];

        sheets(dock).get(0).setSelectedTab(tab(dock, "B"));

        assertThat(changes[0]).isGreaterThan(before);
        assertThat(dock.storeState()).isEqualTo(json("{\"selected\":[\"b\"]}"));
    }

    @Test
    void droppingOnASideStripMakesAColumn() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        int[] changes = {0};
        dock.setOnLayoutChange(() -> changes[0]++);

        drag(tab(dock, "B"));
        assertThat(sideZones(dock)).hasSize(2);
        drop(sideZones(dock).get(1));

        assertThat(dock.getLayout()).isEqualTo(columns("\"a\"", null, "\"b\""));
        assertThat(columnBoxes(dock)).hasSize(2);
        assertThat(sheets(dock)).hasSize(2);
        assertThat(changes[0]).isEqualTo(1);
    }

    @Test
    void droppingOnTheFirstSideStripPutsTheColumnFirst() throws Exception {
        login();
        TabDock dock = dock("a", "b");

        drag(tab(dock, "B"));
        drop(sideZones(dock).get(0));

        assertThat(dock.getLayout()).isEqualTo(columns("\"b\"", null, "\"a\""));
    }

    @Test
    void droppingOnAStripBetweenColumnsMovesTheColumn() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.setLayout(columns("\"a\"", null, "\"b\"", null, "\"c\""));
        assertThat(sideZones(dock)).hasSize(4);

        drag(tab(dock, "A"));
        drop(sideZones(dock).get(3));
        assertThat(dock.getLayout()).isEqualTo(columns("\"b\"", null, "\"c\"", null, "\"a\""));

        drag(tab(dock, "A"));
        drop(sideZones(dock).get(1));
        assertThat(dock.getLayout()).isEqualTo(columns("\"b\"", null, "\"a\"", null, "\"c\""));
    }

    @Test
    void aSheetGoesBetweenTheSheetsOfAnotherColumn() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.setLayout(columns("\"a\"", "\"b\"", null, "\"c\""));
        // strips: a, b, end of the first column; c, end of the second
        assertThat(zones(dock)).hasSize(5);

        drag(tab(dock, "C"));
        drop(zones(dock).get(1));

        assertThat(dock.getLayout()).isEqualTo(columns("\"a\"", "\"c\"", "\"b\""));
        assertThat(columnBoxes(dock)).hasSize(1);
    }

    @Test
    void aLoneTabCanNotGoToItsOwnColumn() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.setLayout(columns("\"a\"", null, "\"b\""));
        int[] changes = {0};
        dock.setOnLayoutChange(() -> changes[0]++);

        drag(tab(dock, "A"));
        drop(zones(dock).get(0));
        // next to itself
        drag(tab(dock, "A"));
        drop(sideZones(dock).get(0));
        drag(tab(dock, "A"));
        drop(sideZones(dock).get(1));

        assertThat(dock.getLayout()).isEqualTo(columns("\"a\"", null, "\"b\""));
        assertThat(changes[0]).isZero();
    }

    @Test
    void aLayoutOfSheetsOnlyIsOneColumn() throws Exception {
        login();
        TabDock dock = dock("a", "b");

        dock.setLayout(json("{\"groups\":[{\"tabs\":[\"b\"]},{\"tabs\":[\"a\"]}]}"));

        assertThat(dock.getLayout()).isEqualTo(columns("\"b\"", "\"a\""));
    }

    @Test
    void droppingATabOnItsOwnSheetKeepsIt() throws Exception {
        login();
        TabDock dock = dock("a");

        drag(tab(dock, "A"));
        drop(sheets(dock).get(0));

        assertThat(dock.getLayout()).isEqualTo(layout("\"a\""));
        assertThat(sheets(dock)).hasSize(1);
    }

    @Test
    void sheetsAreSplitLayouts() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.setLayout(columns("\"a\"", "\"b\"", null, "\"c\""));

        // one split between the columns, one between the sheets of the first column
        List<SplitLayout> splits = descendants(dock, SplitLayout.class);
        assertThat(splits).hasSize(2);
        assertThat(splits.get(0).getOrientation()).isEqualTo(SplitLayout.Orientation.HORIZONTAL);
        assertThat(splits.get(1).getOrientation()).isEqualTo(SplitLayout.Orientation.VERTICAL);
    }

    @Test
    void sizesAreSplitterPositionsOfTheChain() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        JsonObject sized = json("{\"columns\":[{\"groups\":[{\"size\":50,\"tabs\":[\"a\"]},{\"size\":30,\"tabs\":[\"b\"]},"
                + "{\"size\":20,\"tabs\":[\"c\"]}]}]}");

        dock.setLayout(sized);

        List<SplitLayout> splits = descendants(dock, SplitLayout.class);
        assertThat(splits).hasSize(2);
        assertThat(splits.get(0).getSplitterPosition()).isEqualTo(50.0);
        assertThat(splits.get(1).getSplitterPosition()).isEqualTo(60.0);
        assertThat(dock.getLayout()).isEqualTo(sized);
    }

    @Test
    void resizingIsSavedInTheLayout() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.setLayout(layout("\"a\"", "\"b\"", "\"c\""));
        int[] changes = {0};
        dock.setOnLayoutChange(() -> changes[0]++);
        List<SplitLayout> splits = descendants(dock, SplitLayout.class);

        dragEnd(splits.get(0), 25);
        dragEnd(splits.get(1), 40);

        assertThat(changes[0]).isEqualTo(2);
        // 25 %, 40 % of the rest (75 %) = 30 %, 45 %
        assertThat(dock.getLayout()).isEqualTo(json("{\"columns\":[{\"groups\":[{\"size\":25.0,\"tabs\":[\"a\"]},"
                + "{\"size\":30.0,\"tabs\":[\"b\"]},{\"size\":45.0,\"tabs\":[\"c\"]}]}]}"));
    }

    @Test
    void columnsAreResizableToo() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.setLayout(columns("\"a\"", null, "\"b\""));

        dragEnd(descendants(dock, SplitLayout.class).get(0), 70);

        assertThat(dock.getLayout()).isEqualTo(json("{\"columns\":[{\"size\":70.0,\"groups\":[{\"tabs\":[\"a\"]}]},"
                + "{\"size\":30.0,\"groups\":[{\"tabs\":[\"b\"]}]}]}"));
    }

    @Test
    void aNewSheetGetsTheAverageSize() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.setLayout(json("{\"columns\":[{\"groups\":[{\"size\":70,\"tabs\":[\"a\"]},{\"size\":30,\"tabs\":[\"b\"]}]}]}"));

        drag(tab(dock, "C"));
        // the end strip of the column
        drop(zones(dock).get(zones(dock).size() - 1));

        // 70, 30 and 50 (the average) of 150
        List<SplitLayout> splits = descendants(dock, SplitLayout.class);
        assertThat(splits).hasSize(2);
        assertThat(splits.get(0).getSplitterPosition()).isEqualTo(70.0 / 150 * 100);
    }

    // ---- select and enabled

    @Test
    void selectShowsTheTabInItsSheet() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        TabSheet sheet = sheets(dock).get(0);
        sheet.setSelectedTab(tab(dock, "B"));

        assertThat(dock.select("a")).isTrue();

        assertThat(sheet.getSelectedTab().getLabel()).isEqualTo("A");
        assertThat(dock.storeState()).isEqualTo(json("{\"selected\":[\"a\"]}"));
        assertThat(dock.select("nothing")).isFalse();
    }

    @Test
    void selectFindsTheTabWhereTheUserMovedIt() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        drag(tab(dock, "A"));
        drop(zones(dock).get(zones(dock).size() - 1));
        TabSheet sheetOfB = sheets(dock).get(0);
        sheetOfB.setSelectedTab(tab(dock, "C"));

        assertThat(dock.select("b")).isTrue();

        assertThat(sheetOfB.getSelectedTab().getLabel()).isEqualTo("B");
    }

    @Test
    void selectTellsTheStateListener() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        sheets(dock).get(0).setSelectedTab(tab(dock, "B"));
        int[] changes = {0};
        dock.setOnStateChange(() -> changes[0]++);

        dock.select("a");
        dock.select("a");

        // the second one changes nothing
        assertThat(changes[0]).isEqualTo(1);
    }

    @Test
    void tabsExceptOneCanBeDisabled() throws Exception {
        login();
        TabDock dock = new TabDock();
        Div a = new Div();
        Div b = new Div();
        dock.add("a", "A", a);
        dock.add("b", "B", b);
        ui.add(dock);
        dock.select("b");
        // the sheet itself disables the content of the tab it does not show
        assertThat(a.getElement().isEnabled()).isFalse();

        dock.setTabsEnabled(false, "b");

        assertThat(tab(dock, "A").isEnabled()).isFalse();
        assertThat(tab(dock, "B").isEnabled()).isTrue();
        assertThat(b.getElement().isEnabled()).isTrue();

        // a tab that comes later is disabled too
        Div c = new Div();
        dock.add("c", "C", c);
        assertThat(tab(dock, "C").isEnabled()).isFalse();

        dock.setTabsEnabled(true, null);
        assertThat(tab(dock, "A").isEnabled()).isTrue();
        assertThat(tab(dock, "C").isEnabled()).isTrue();
        assertThat(b.getElement().isEnabled()).isTrue();
    }

    @Test
    void theShownContentOfADisabledTabIsDisabledAndEnabledAgain() throws Exception {
        login();
        TabDock dock = new TabDock();
        Div a = new Div();
        Div b = new Div();
        dock.add("a", "A", a);
        // the second sheet shows b
        dock.add("b", "B", b);
        ui.add(dock);
        drag(tab(dock, "B"));
        drop(zones(dock).get(zones(dock).size() - 1));
        assertThat(a.getElement().isEnabled()).isTrue();
        assertThat(b.getElement().isEnabled()).isTrue();

        dock.setTabsEnabled(false, "a");

        assertThat(a.getElement().isEnabled()).isTrue();
        assertThat(b.getElement().isEnabled()).isFalse();

        dock.setTabsEnabled(true, null);
        assertThat(b.getElement().isEnabled()).isTrue();
    }

    // ---- minimizing

    private static List<Button> barIcons(TabDock dock) {
        return descendants(dock, Button.class).stream()
                .filter(button -> button.getClassNames().contains(CssStyles.TAB_DOCK_BAR_ICON)).collect(Collectors.toList());
    }

    private static Div bar(TabDock dock) {
        return divs(dock, CssStyles.TAB_DOCK_BAR).get(0);
    }

    private static void click(Button button) {
        ComponentUtil.fireEvent(button, new ClickEvent<>(button));
    }

    @Test
    void aMinimizedTabLeavesItsSheetAndShowsInTheBar() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        Div content = new Div();
        dock.add("b", "B", content);

        assertThat(bar(dock).isVisible()).isFalse();
        assertThat(dock.minimize("b")).isTrue();

        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "C");
        assertThat(dock.isMinimized("b")).isTrue();
        assertThat(bar(dock).isVisible()).isTrue();
        assertThat(barIcons(dock)).hasSize(1);
        // the layout keeps its place, and says what is minimized
        assertThat(dock.getLayout()).isEqualTo(json("{\"columns\":[{\"groups\":[{\"tabs\":[\"a\",\"b\",\"c\"]}]}],\"minimized\":[\"b\"]}"));
        // the content is alive, not in a sheet
        assertThat(content.getParent()).isEmpty();
    }

    @Test
    void aHiddenBarStillLetsTabsMinimizeAndComeBack() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.setMinimizedBarVisible(false);

        assertThat(dock.minimize("b")).isTrue();
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "C");
        assertThat(bar(dock).isVisible()).isFalse();
        assertThat(barIcons(dock)).isEmpty();

        // shown again, the bar has the tab that is minimized
        dock.setMinimizedBarVisible(true);
        assertThat(bar(dock).isVisible()).isTrue();
        assertThat(barIcons(dock)).hasSize(1);
        dock.setMinimizedBarVisible(false);
        assertThat(dock.restore("b")).isTrue();
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B", "C");
        assertThat(bar(dock).isVisible()).isFalse();
    }

    @Test
    void restoringATabPutsItBackWhereItWas() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        List<JsonObject> changes = new java.util.ArrayList<>();
        dock.minimize("b");
        dock.setOnLayoutChange(() -> changes.add(dock.getLayout()));

        click(barIcons(dock).get(0));

        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B", "C");
        assertThat(sheets(dock).get(0).getSelectedTab().getLabel()).isEqualTo("B");
        assertThat(dock.isMinimized("b")).isFalse();
        assertThat(bar(dock).isVisible()).isFalse();
        assertThat(dock.getLayout()).isEqualTo(layout("\"a\",\"b\",\"c\""));
        assertThat(changes).hasSize(1);
    }

    @Test
    void theMinimizeButtonOfATabMinimizesIt() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        Button minimize = descendants(tab(dock, "B"), Button.class).get(0);
        assertThat(minimize.getClassNames()).contains(CssStyles.TAB_DOCK_MINIMIZE);

        click(minimize);

        assertThat(captions(sheets(dock).get(0))).containsExactly("A");
        assertThat(barIcons(dock)).hasSize(1);
    }

    @Test
    void theLayoutOfTheDockIsFrozenWithItsTabs() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.minimize("c");
        Button minimize = descendants(tab(dock, "B"), Button.class).get(0);
        assertThat(bar(dock).isEnabled()).isTrue();
        assertThat(minimize.isEnabled()).isTrue();

        dock.setTabsEnabled(false, "a");

        // the icon of the bar would restore a tab that is disabled, which shows a blank screen
        assertThat(bar(dock).isEnabled()).isFalse();
        assertThat(minimize.isEnabled()).isFalse();

        dock.setTabsEnabled(true, null);
        assertThat(bar(dock).isEnabled()).isTrue();
        assertThat(minimize.isEnabled()).isTrue();
    }

    @Test
    void aTabThatIsNotMinimizableStays() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.setMinimizable("a", false);

        assertThat(dock.minimize("a")).isFalse();
        assertThat(descendants(tab(dock, "A"), Button.class).get(0).isVisible()).isFalse();
        assertThat(descendants(tab(dock, "B"), Button.class).get(0).isVisible()).isTrue();
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B");

        // also for a tab that comes later
        TabDock later = new TabDock();
        later.setMinimizable("x", false);
        later.add("x", "X", new Div());
        assertThat(later.minimize("x")).isFalse();
    }

    @Test
    void aDockThatIsNotDetachableHasNoMinimizing() throws Exception {
        login();
        TabDock dock = new TabDock(false);
        dock.add("a", "A", new Div());

        assertThat(dock.minimize("a")).isFalse();
        assertThat(descendants(dock, Button.class)).isEmpty();
    }

    @Test
    void aSheetWithOnlyMinimizedTabsComesBackWhereItWas() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.setLayout(columns("\"a\"", null, "\"b\"", "\"c\""));
        assertThat(columnBoxes(dock)).hasSize(2);

        dock.minimize("a");
        assertThat(columnBoxes(dock)).hasSize(1);
        assertThat(dock.getLayout().getAsJsonArray("columns")).hasSize(2);

        dock.restore("a");
        assertThat(columnBoxes(dock)).hasSize(2);
        assertThat(captions(sheets(dock).get(0))).containsExactly("A");
        assertThat(captions(sheets(dock).get(1))).containsExactly("B");
    }

    @Test
    void theSheetShowsAnotherTabWhenTheSelectedOneIsMinimized() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.select("b");

        dock.minimize("b");

        assertThat(sheets(dock).get(0).getSelectedTab().getLabel()).isIn("A", "C");
        assertThat(dock.storeState().has("selected")).isTrue();
        assertThat(dock.storeState().getAsJsonArray("selected").toString()).doesNotContain("\"b\"");

        dock.restore("b");
        assertThat(sheets(dock).get(0).getSelectedTab().getLabel()).isEqualTo("B");
    }

    @Test
    void selectingAMinimizedTabRestoresIt() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.minimize("b");

        assertThat(dock.select("b")).isTrue();

        assertThat(dock.isMinimized("b")).isFalse();
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B");
        assertThat(sheets(dock).get(0).getSelectedTab().getLabel()).isEqualTo("B");
    }

    @Test
    void theNextTabSkipsTheMinimizedOnes() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.select("a");
        dock.minimize("b");

        dock.selectRelative(1);

        assertThat(sheets(dock).get(0).getSelectedTab().getLabel()).isEqualTo("C");
    }

    @Test
    void theBarCanBeMovedToEverySide() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        List<JsonObject> changes = new java.util.ArrayList<>();
        dock.setOnLayoutChange(() -> changes.add(dock.getLayout()));
        dock.minimize("b");
        changes.clear();

        assertThat(dock.getDockSide()).isEqualTo(TabDock.DockSide.LEFT);
        assertThat(dock.getClassNames()).contains(CssStyles.TAB_DOCK_AT_LEFT);

        dock.setDockSide(TabDock.DockSide.BOTTOM);

        assertThat(dock.getClassNames()).contains(CssStyles.TAB_DOCK_AT_BOTTOM).doesNotContain(CssStyles.TAB_DOCK_AT_LEFT);
        assertThat(dock.getLayout().get("dock").getAsString()).isEqualTo("bottom");
        assertThat(changes).hasSize(1);
        // no change, no event
        dock.setDockSide(TabDock.DockSide.BOTTOM);
        assertThat(changes).hasSize(1);
        for (TabDock.DockSide side : TabDock.DockSide.values()) {
            dock.setDockSide(side);
            assertThat(dock.getDockSide()).isEqualTo(side);
            assertThat(dock.getClassNames().stream().filter(name -> name.startsWith("tab-dock-at-"))).hasSize(1);
        }
    }

    @Test
    void theMoveButtonSendsTheBarToTheNextSideClockwise() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.minimize("b");
        Button move = descendants(bar(dock), Button.class).stream()
                .filter(button -> button.getClassNames().contains(CssStyles.TAB_DOCK_BAR_MOVE)).findFirst().orElseThrow();

        List<TabDock.DockSide> sides = new java.util.ArrayList<>();
        for (int i = 0; i < 4; i++) {
            click(descendants(bar(dock), Button.class).stream()
                    .filter(button -> button.getClassNames().contains(CssStyles.TAB_DOCK_BAR_MOVE)).findFirst().orElseThrow());
            sides.add(dock.getDockSide());
        }

        assertThat(move).isNotNull();
        assertThat(sides).containsExactly(TabDock.DockSide.TOP, TabDock.DockSide.RIGHT, TabDock.DockSide.BOTTOM, TabDock.DockSide.LEFT);
    }

    @Test
    void theMinimizedTabsAndTheSideAreAppliedWithTheLayout() throws Exception {
        login();
        TabDock source = dock("a", "b", "c");
        source.minimize("c");
        source.minimize("a");
        source.setDockSide(TabDock.DockSide.RIGHT);
        JsonObject saved = source.getLayout();
        assertThat(saved.getAsJsonArray("minimized").toString()).isEqualTo("[\"c\",\"a\"]");

        TabDock dock = dock("a", "b", "c");
        dock.setLayout(saved);

        assertThat(captions(sheets(dock).get(0))).containsExactly("B");
        assertThat(barIcons(dock)).hasSize(2);
        assertThat(dock.getDockSide()).isEqualTo(TabDock.DockSide.RIGHT);
        assertThat(dock.getLayout()).isEqualTo(saved);

        // a layout without them restores everything
        dock.setLayout(layout("\"a\",\"b\",\"c\""));
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B", "C");
        assertThat(bar(dock).isVisible()).isFalse();
        assertThat(dock.getDockSide()).isEqualTo(TabDock.DockSide.LEFT);
    }

    @Test
    void aTabThatComesLaterIsMinimizedWhenTheLayoutSaysSo() throws Exception {
        login();
        TabDock dock = dock("a");
        dock.setLayout(json("{\"columns\":[{\"groups\":[{\"tabs\":[\"a\",\"extra\"]}]}],\"minimized\":[\"extra\"]}"));
        assertThat(barIcons(dock)).isEmpty();

        dock.add("extra", "Extra", new Div());

        assertThat(captions(sheets(dock).get(0))).containsExactly("A");
        assertThat(barIcons(dock)).hasSize(1);
    }

    @Test
    void theIconOfATabHasItsDescription() throws Exception {
        login();
        TabDock dock = new TabDock();
        dock.add("a", "A", new Div());
        dock.add("b", "Side Query", "SQ", new Div());
        dock.minimize("b");

        Button icon = barIcons(dock).get(0);
        assertThat(icon.getAriaLabel()).hasValueSatisfying(label -> assertThat(label).endsWith("Side Query"));
        assertThat(descendants(icon, com.vaadin.flow.component.html.Image.class).get(0).getAlt()).hasValue("Side Query");
        assertThat(descendants(icon, com.vaadin.flow.component.html.Image.class).get(0).getSrc()).startsWith("data:image/svg+xml;base64,");
    }

    private static List<String> iconCaptions(TabDock dock) {
        return barIcons(dock).stream()
                .map(icon -> descendants(icon, com.vaadin.flow.component.html.Image.class).get(0).getAlt().orElseThrow())
                .collect(Collectors.toList());
    }

    private static void dragIcon(Button source, Button target) {
        ComponentUtil.fireEvent(source, new DragStartEvent<>(source, true));
        drop(target);
    }

    @Test
    void theIconsOfTheBarAreAlphabeticalUntilTheUserOrdersThem() throws Exception {
        login();
        TabDock dock = dock("z", "m", "a", "b");
        dock.minimize("z");
        dock.minimize("m");
        dock.minimize("a");

        assertThat(iconCaptions(dock)).containsExactly("A", "M", "Z");
        assertThat(dock.getLayout().has("barOrder")).isFalse();
        // not the order they were minimized in
        assertThat(dock.getLayout().getAsJsonArray("minimized").toString()).isEqualTo("[\"z\",\"m\",\"a\"]");

        dock.minimize("b");
        assertThat(iconCaptions(dock)).containsExactly("A", "B", "M", "Z");
    }

    @Test
    void anIconDroppedOnAnotherOneTakesItsPlaceAndTheOrderIsSaved() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c", "d");
        List<JsonObject> changes = new java.util.ArrayList<>();
        dock.minimize("a");
        dock.minimize("b");
        dock.minimize("c");
        dock.setOnLayoutChange(() -> changes.add(dock.getLayout()));

        // forward: A takes the place of C
        dragIcon(barIcons(dock).get(0), barIcons(dock).get(2));
        assertThat(iconCaptions(dock)).containsExactly("B", "C", "A");
        assertThat(changes).hasSize(1);
        // back: A takes the place of B
        dragIcon(barIcons(dock).get(2), barIcons(dock).get(0));
        assertThat(iconCaptions(dock)).containsExactly("A", "B", "C");
        // an icon dropped on itself changes nothing
        dragIcon(barIcons(dock).get(1), barIcons(dock).get(1));
        assertThat(changes).hasSize(2);

        dragIcon(barIcons(dock).get(2), barIcons(dock).get(0));
        assertThat(iconCaptions(dock)).containsExactly("C", "A", "B");
        JsonObject saved = dock.getLayout();
        assertThat(saved.getAsJsonArray("barOrder").toString()).isEqualTo("[\"c\",\"a\",\"b\"]");

        TabDock later = dock("a", "b", "c", "d");
        later.setLayout(saved);
        assertThat(iconCaptions(later)).containsExactly("C", "A", "B");
        assertThat(later.getLayout()).isEqualTo(saved);
    }

    @Test
    void aDroppedIconOutsideTheBarDoesNothing() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.minimize("a");
        dock.minimize("b");
        // a drop that was not started on an icon (a tab, say)
        drop(barIcons(dock).get(1));

        assertThat(iconCaptions(dock)).containsExactly("A", "B");
        assertThat(dock.getLayout().has("barOrder")).isFalse();
    }

    @Test
    void aTabThatIsNotInTheBarKeepsItsPlaceInTheOrder() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c", "d");
        dock.minimize("a");
        dock.minimize("b");
        dock.minimize("c");
        dragIcon(barIcons(dock).get(0), barIcons(dock).get(2));
        assertThat(iconCaptions(dock)).containsExactly("B", "C", "A");

        // B comes back and is minimized again: it is where the user put it, D (never placed) comes after the placed ones
        dock.restore("b");
        dock.minimize("d");
        dock.minimize("b");

        assertThat(iconCaptions(dock)).containsExactly("B", "C", "A", "D");
    }

    // ---- closing

    @Test
    void aClosableTabHasACloseButtonInsteadOfMinimizing() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.setClosable("b", true);

        assertThat(dock.isClosable("b")).isTrue();
        assertThat(dock.minimize("b")).isFalse();
        List<Button> visible = descendants(tab(dock, "B"), Button.class).stream().filter(Button::isVisible).toList();
        assertThat(visible).hasSize(1);
        // A keeps its minimize button only
        assertThat(descendants(tab(dock, "A"), Button.class)).hasSize(1);

        dock.setClosable("b", false);
        assertThat(descendants(tab(dock, "B"), Button.class).get(0).isVisible()).isTrue();
        assertThat(dock.minimize("b")).isTrue();
    }

    @Test
    void closingRemovesTheTabAndItsPlaceInTheLayout() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.setLayout(columns("\"a\"", null, "\"b\"", "\"c\""));
        dock.setClosable("b", true);
        List<String> closed = new java.util.ArrayList<>();
        List<JsonObject> changes = new java.util.ArrayList<>();
        dock.setOnClose(closed::add);
        dock.setOnLayoutChange(() -> changes.add(dock.getLayout()));

        click(visibleButton(tab(dock, "B")));

        assertThat(closed).containsExactly("b");
        assertThat(changes).hasSize(1);
        assertThat(dock.getLayout()).isEqualTo(columns("\"a\"", null, "\"c\""));
        assertThat(captions(sheets(dock).get(1))).containsExactly("C");
        // added again it is a new tab, in the first sheet
        dock.add("b", "B", new Div());
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B");
    }

    @Test
    void closingTheLastTabOfASheetDropsTheSheet() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.setLayout(columns("\"a\"", null, "\"b\""));
        assertThat(columnBoxes(dock)).hasSize(2);

        assertThat(dock.close("b")).isTrue();

        assertThat(columnBoxes(dock)).hasSize(1);
        assertThat(dock.getLayout()).isEqualTo(layout("\"a\""));
        assertThat(dock.close("b")).isFalse();
    }

    @Test
    void aMinimizedTabThatBecomesClosableComesBack() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.minimize("b");
        assertThat(bar(dock).isVisible()).isTrue();

        dock.setClosable("b", true);

        assertThat(dock.isMinimized("b")).isFalse();
        assertThat(bar(dock).isVisible()).isFalse();
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B");
    }

    @Test
    void aTabOfANotDetachableDockCanBeClosable() throws Exception {
        login();
        TabDock dock = new TabDock(false);
        dock.setClosable("a", true);
        dock.add("a", "A", new Div());
        dock.add("b", "B", new Div());

        assertThat(descendants(dock, Button.class)).hasSize(1);
        click(descendants(dock, Button.class).get(0));
        assertThat(captions(sheets(dock).get(0))).containsExactly("B");
    }

    @Test
    void theCaptionChangesAndKeepsTheButton() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.setClosable("b", true);

        assertThat(dock.setCaption("b", "Renamed")).isTrue();

        Tab tab = tab(dock, "Renamed");
        assertThat(visibleButton(tab)).isNotNull();
        click(visibleButton(tab));
        assertThat(captions(sheets(dock).get(0))).containsExactly("A");
        assertThat(dock.setCaption("b", "Gone")).isFalse();
    }

    @Test
    void closeButtonsAreFrozenWithTheTabs() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.setClosable("b", true);
        Button close = visibleButton(tab(dock, "B"));

        dock.setTabsEnabled(false, "a");
        assertThat(close.isEnabled()).isFalse();
        dock.setTabsEnabled(true, null);
        assertThat(close.isEnabled()).isTrue();
    }

    private static Button visibleButton(Tab tab) {
        return descendants(tab, Button.class).stream().filter(Button::isVisible).findFirst().orElseThrow();
    }

    /**
     * The content of a dialog is not in the UI in the test, the drag and drop events need it: the dock is moved there.
     */
    private void attached(TabDock dock) {
        dock.removeFromParent();
        ui.add(dock);
    }

    private static void doubleClick(Tab tab) {
        tab.getElement().getNode().getFeature(ElementListenerMap.class)
                .fireEvent(new DomEvent(tab.getElement(), "dblclick", tools.jackson.databind.node.JsonNodeFactory.instance.objectNode()));
    }

    @Test
    void aDoubleClickMaximizesATabAndAnotherBringsTheDockBack() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c", "d");
        dock.setLayout(columns("\"a\",\"b\"", "\"c\"", null, "\"d\""));
        dock.minimize("d");
        dock.minimize("c");
        dock.restore("c");
        dock.select("a");
        JsonObject layout = dock.getLayout();
        List<JsonObject> changes = new java.util.ArrayList<>();
        dock.setOnLayoutChange(() -> changes.add(dock.getLayout()));

        doubleClick(tab(dock, "B"));

        // B alone, in the whole dock: no other sheet, no other tab, no bar
        assertThat(dock.getMaximizedId()).isEqualTo("b");
        assertThat(sheets(dock)).hasSize(1);
        assertThat(captions(sheets(dock).get(0))).containsExactly("B");
        assertThat(columnBoxes(dock)).hasSize(1);
        assertThat(bar(dock).isVisible()).isFalse();
        assertThat(dock.getLayout()).isEqualTo(layout);
        assertThat(changes).isEmpty();

        doubleClick(tab(dock, "B"));

        assertThat(dock.getMaximizedId()).isNull();
        assertThat(sheets(dock)).hasSize(2);
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B");
        assertThat(captions(sheets(dock).get(1))).containsExactly("C");
        assertThat(sheets(dock).get(0).getSelectedTab().getLabel()).isEqualTo("B");
        assertThat(bar(dock).isVisible()).isTrue();
        assertThat(dock.getLayout()).isEqualTo(layout);
        assertThat(changes).isEmpty();
    }

    @Test
    void theSizesComeBackAfterMaximizing() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.setLayout(json("{\"columns\":[{\"size\":30,\"groups\":[{\"tabs\":[\"a\"]}]},{\"size\":70,\"groups\":[{\"tabs\":[\"b\"]}]}]}"));
        JsonObject layout = dock.getLayout();

        assertThat(dock.maximize("a")).isTrue();
        assertThat(descendants(dock, SplitLayout.class)).isEmpty();
        assertThat(dock.unmaximize()).isTrue();

        assertThat(dock.getLayout()).isEqualTo(layout);
        assertThat(descendants(dock, SplitLayout.class).get(0).getSplitterPosition()).isEqualTo(30.0);
        assertThat(dock.unmaximize()).isFalse();
    }

    @Test
    void showingAnotherTabEndsMaximizing() throws Exception {
        login();
        TabDock dock = dock("a", "b", "c");
        dock.setLayout(columns("\"a\"", null, "\"b\",\"c\""));

        dock.maximize("a");
        assertThat(dock.select("c")).isTrue();

        assertThat(dock.getMaximizedId()).isNull();
        assertThat(sheets(dock)).hasSize(2);
        assertThat(sheets(dock).get(1).getSelectedTab().getLabel()).isEqualTo("C");

        // minimizing or closing the maximized tab ends it as well
        dock.maximize("b");
        dock.minimize("b");
        assertThat(dock.getMaximizedId()).isNull();
        assertThat(captions(sheets(dock).get(1))).containsExactly("C");
        dock.restore("b");
        dock.maximize("b");
        dock.setClosable("b", true);
        dock.close("b");
        assertThat(dock.getMaximizedId()).isNull();
        assertThat(sheets(dock)).hasSize(2);
    }

    @Test
    void aMaximizedTabCannotBeDraggedAndAFrozenDockDoesNotMaximize() throws Exception {
        login();
        TabDock dock = dock("a", "b");
        dock.maximize("a");
        assertThat(tab(dock, "A").getElement().getProperty("draggable", "")).isNotEqualTo("true");
        dock.unmaximize();
        assertThat(tab(dock, "A").getElement().getProperty("draggable", "")).isEqualTo("true");

        dock.setTabsEnabled(false, null);
        doubleClick(tab(dock, "A"));
        assertThat(dock.getMaximizedId()).isNull();
        assertThat(sheets(dock).get(0).getTabCount()).isEqualTo(2);
    }

    @Test
    void aDockThatIsNotDetachableDoesNotMaximize() throws Exception {
        login();
        TabDock dock = new TabDock(false);
        dock.add("a", "A", new Div());
        dock.add("b", "B", new Div());
        ui.add(dock);

        assertThat(dock.maximize("a")).isFalse();
        assertThat(captions(sheets(dock).get(0))).containsExactly("A", "B");
    }
}
