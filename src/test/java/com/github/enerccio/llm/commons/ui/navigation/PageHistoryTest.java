package com.github.enerccio.llm.commons.ui.navigation;

import com.github.enerccio.llm.commons.ui.navigation.PageHistory.Change;
import com.github.enerccio.llm.commons.ui.navigation.PageHistory.Step;
import com.github.mvysny.kaributesting.v10.MockVaadin;
import com.vaadin.flow.component.ModalityMode;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.router.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/** Back and Forward over views and dialogs, with a browser that keeps its steps as a real one does. */
class PageHistoryTest {

    /** A page with one place, which may ask before it is left. */
    private static final class Page implements PageHistory.View {
        private Map<String, String> at = Map.of();
        private Consumer<Runnable> asks = Runnable::run;

        @Override
        public Map<String, String> location() {
            return at;
        }

        @Override
        public void leave(Map<String, String> target, Runnable then) {
            asks.accept(then);
        }

        @Override
        public void show(Map<String, String> location) {
            // a place that is gone shows the start
            at = "gone".equals(location.get("view")) ? Map.of() : location;
        }

        private void open(String view, Change change) {
            at = view.isEmpty() ? Map.of() : Map.of("view", view);
            PageHistory.changed(change);
            settle();
        }
    }

    /** The browser reports a move the server asked for after the response, as a real one. */
    private static final class FakeBrowser implements PageHistory.Browser {
        private final List<Step> steps = new ArrayList<>();
        private final List<Integer> moves = new ArrayList<>();
        private int index;
        private boolean slow;
        private Runnable settling;

        @Override
        public void push(Step step) {
            steps.subList(index + 1, steps.size()).clear();
            steps.add(step);
            index++;
        }

        @Override
        public void replace(Step step) {
            steps.set(index, step);
        }

        @Override
        public void go(int by, Step from) {
            assertThat(from).as("counted from where the browser is").isEqualTo(steps.get(index));
            moves.add(by);
        }

        @Override
        public void settled(Step at, Runnable then) {
            assertThat(at).isEqualTo(steps.get(index));
            if (slow) {
                settling = then;
            } else {
                then.run();
            }
        }
    }

    private static FakeBrowser browser;
    private static PageHistory history;
    private Page page;

    @BeforeEach
    void setUp() {
        MockVaadin.setup();
        page = new Page();
        browser = new FakeBrowser();
        start("");
    }

    @AfterEach
    void tearDown() {
        MockVaadin.tearDown();
    }

    private void start(String address) {
        history = PageHistory.of(UI.getCurrent());
        history.setBrowser(browser);
        browser.steps.clear();
        browser.steps.add(PageHistory.step(new Location(address)));
        browser.index = 0;
        history.start(page, UI.getCurrent(), new Location(address));
        settle();
    }

    /** The response is sent, the browser does what it asks and tells of open dialogs, until nothing is left. */
    private static void settle() {
        for (int i = 0; i < 10; i++) {
            MockVaadin.clientRoundtrip();
            history.sync();
            if (!browser.moves.isEmpty()) {
                browser.index += browser.moves.removeFirst();
                history.moved(browser.steps.get(browser.index));
            }
        }
        assertThat(browser.moves).isEmpty();
    }

    private static void press(int by) {
        browser.index += by;
        history.moved(browser.steps.get(browser.index));
        settle();
    }

    private static List<String> steps() {
        return browser.steps.stream()
                .map(step -> step.view().getOrDefault("view", "") + "+".repeat(step.dialogs())).toList();
    }

    private static Dialog dialog() {
        Dialog dialog = new Dialog();
        dialog.open();
        settle();
        return dialog;
    }

    @Test
    void backAndForwardMoveBetweenTheViews() {
        page.open("a", Change.OPEN);
        page.open("b", Change.OPEN);
        assertThat(steps()).containsExactly("", "a", "b");

        press(-1);
        assertThat(page.at).containsEntry("view", "a");
        press(-1);
        assertThat(page.at).isEmpty();
        press(2);
        assertThat(page.at).containsEntry("view", "b");
        assertThat(steps()).containsExactly("", "a", "b");
        assertThat(browser.index).isEqualTo(2);
    }

    @Test
    void thePlaceInTheAddressIsShownAtTheStart() {
        start("?view=a&dialog=1");
        assertThat(page.at).containsExactly(Map.entry("view", "a"));
        assertThat(steps()).as("the dialog is not open").containsExactly("a");

        start("?view=gone");
        assertThat(page.at).isEmpty();
        assertThat(steps()).containsExactly("");
    }

    @Test
    void theArrowUpGoesBackWhereTheUserCameFrom() {
        page.open("list", Change.OPEN);
        page.open("item", Change.OPEN);
        page.open("list", Change.BACK);
        assertThat(browser.index).isEqualTo(1);
        press(1);
        assertThat(page.at).containsEntry("view", "item");

        // not from the list: a step of its own
        page.open("other", Change.OPEN);
        page.open("list", Change.BACK);
        assertThat(steps()).containsExactly("", "list", "item", "other", "list");
    }

    @Test
    void anotherAddressOfTheSamePlaceReplacesTheStep() {
        page.open("new", Change.OPEN);
        page.open("5", Change.REPLACE);
        assertThat(steps()).containsExactly("", "5");
    }

    @Test
    void backClosesTheTopDialogAndKeepsTheView() {
        page.open("a", Change.OPEN);
        Dialog lower = dialog();
        Dialog upper = dialog();
        assertThat(steps()).containsExactly("", "a", "a+", "a++");

        press(-1);
        assertThat(upper.isOpened()).isFalse();
        assertThat(lower.isOpened()).isTrue();
        press(-1);
        assertThat(lower.isOpened()).isFalse();
        assertThat(page.at).containsEntry("view", "a");
        press(-1);
        assertThat(page.at).isEmpty();
    }

    @Test
    void aDialogClosedByItsButtonLeavesNoStepBehind() {
        page.open("a", Change.OPEN);
        dialog().close();
        settle();
        assertThat(browser.index).isEqualTo(1);
        press(-1);
        assertThat(page.at).isEmpty();
    }

    @Test
    void forwardDoesNotOpenAClosedDialog() {
        page.open("a", Change.OPEN);
        dialog();
        press(-1);
        press(1);
        assertThat(browser.index).isEqualTo(1);
        assertThat(page.at).containsEntry("view", "a");
    }

    @Test
    void aViewOpenedFromADialogWaitsUntilTheRouterHasMadeTheMove() {
        page.open("a", Change.OPEN);
        Dialog dialog = dialog();
        browser.slow = true;
        dialog.close();
        page.open("b", Change.OPEN);
        assertThat(steps()).as("the dialog's step is left, the router is not done").containsExactly("", "a", "a+");
        assertThat(browser.index).isEqualTo(1);
        // the router tells of the same move again
        history.moved(browser.steps.get(browser.index));
        settle();
        assertThat(page.at).containsEntry("view", "b");
        assertThat(steps()).containsExactly("", "a", "a+");

        browser.settling.run();
        settle();
        assertThat(steps()).containsExactly("", "a", "b");
        assertThat(page.at).containsEntry("view", "b");
        press(-1);
        assertThat(page.at).containsEntry("view", "a");
    }

    @Test
    void aViewOpenedFromADialogTakesTheDialogsStep() {
        page.open("a", Change.OPEN);
        Dialog dialog = dialog();
        dialog.close();
        page.open("b", Change.OPEN);
        assertThat(steps()).containsExactly("", "a", "b");
        press(-1);
        assertThat(page.at).containsEntry("view", "a");
    }

    @Test
    void aDialogEscDoesNotCloseStaysOnBack() {
        page.open("a", Change.OPEN);
        Dialog dialog = new Dialog();
        dialog.setCloseOnEsc(false);
        dialog.open();
        settle();
        press(-1);
        assertThat(dialog.isOpened()).isTrue();
        assertThat(browser.steps.get(browser.index).dialogs()).isEqualTo(1);
        press(-1);
        assertThat(dialog.isOpened()).as("again").isTrue();
        assertThat(steps()).containsExactly("", "a", "a+");
    }

    @Test
    void aDialogWithACloseListenerIsAsked() {
        Dialog dialog = new Dialog();
        List<String> asked = new ArrayList<>();
        dialog.addDialogCloseActionListener(_ -> asked.add("close"));
        dialog.open();
        settle();
        press(-1);
        assertThat(asked).containsExactly("close");
        assertThat(dialog.isOpened()).isTrue();
        assertThat(browser.index).isEqualTo(1);
    }

    @Test
    void aWindowBesideThePageIsNoStep() {
        Dialog window = new Dialog();
        window.setModality(ModalityMode.MODELESS);
        window.open();
        settle();
        assertThat(steps()).containsExactly("");
        page.open("a", Change.OPEN);
        press(-1);
        assertThat(window.isOpened()).isTrue();
        assertThat(page.at).isEmpty();
    }

    @Test
    void aPageThatRefusesToLeaveStays() {
        page.open("a", Change.OPEN);
        page.open("b", Change.OPEN);
        page.asks = _ -> { };
        press(-1);
        assertThat(page.at).containsEntry("view", "b");
        assertThat(browser.index).isEqualTo(2);
        assertThat(steps()).containsExactly("", "a", "b");
    }

    @Test
    void aPageThatAsksLeavesOrStaysByTheAnswer() {
        page.open("a", Change.OPEN);
        page.open("b", Change.OPEN);
        Dialog question = new Dialog();
        List<Runnable> leave = new ArrayList<>();
        page.asks = then -> {
            leave.add(then);
            question.open();
        };
        press(-1);
        assertThat(page.at).as("while asked").containsEntry("view", "b");
        question.close();
        settle();
        assertThat(page.at).containsEntry("view", "b");
        assertThat(browser.index).isEqualTo(2);

        press(-1);
        question.close();
        leave.getLast().run();
        settle();
        assertThat(page.at).containsEntry("view", "a");
        assertThat(browser.index).isEqualTo(1);
        assertThat(steps()).containsExactly("", "a", "b");
    }

    @Test
    void stepsFromBeforeAReloadAreShownToo() {
        start("?view=b");
        browser.steps.addFirst(new Step(Map.of("view", "a"), 0));
        browser.index = 1;
        press(-1);
        assertThat(page.at).containsEntry("view", "a");
        // refused at a step not known here: the page gets a step of its own again
        browser.steps.addFirst(new Step(Map.of("view", "z"), 0));
        browser.index = 1;
        page.asks = _ -> { };
        press(-1);
        assertThat(page.at).containsEntry("view", "a");
        assertThat(browser.steps.get(browser.index).view()).containsEntry("view", "a");
    }

    @Test
    void aPageThatIsNotShownMakesNoSteps() {
        Div root = new Div();
        UI.getCurrent().add(root);
        history.start(page, root, new Location(""));
        settle();
        page.open("a", Change.OPEN);
        assertThat(steps()).containsExactly("", "a");

        // another route is shown: the steps are the router's
        UI.getCurrent().remove(root);
        page.open("b", Change.OPEN);
        page.open("c", Change.REPLACE);
        Dialog dialog = dialog();
        assertThat(steps()).containsExactly("", "a");
        assertThat(browser.index).isEqualTo(1);
        dialog.close();
        settle();

        UI.getCurrent().add(root);
        page.open("d", Change.OPEN);
        assertThat(steps()).containsExactly("", "a", "d");
    }
}
