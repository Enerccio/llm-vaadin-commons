package com.github.enerccio.llm.commons.ui.components;

import com.github.enerccio.llm.commons.utils.BuildInfo;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.service.run.Runs;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.JavascriptLibrary;
import com.github.enerccio.llm.commons.ui.jobs.JobFormat;
import com.github.enerccio.llm.commons.ui.widgets.DesktopNotifier;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.DetachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.Icon;
import com.vaadin.flow.component.progressbar.ProgressBar;
import com.vaadin.flow.dom.ElementUtil;
import com.vaadin.flow.shared.Registration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.time.Instant;
import java.util.*;

/**
 * The panel of the runs (bottom left of every page, above the application's windows as the help assistant is): every run of the user that works
 * on something now, from any of the user's pages, a command or a plugin: what it does and on what, whether it waits for the model
 * (and how many requests are before it), the end of what the model writes, and <b>Stop</b> (with <b>Pause</b> / <b>Resume</b> for a
 * {@link Runs.Builder#pausable pausable} run). The windows of this page that were folded
 * into it (a model window of the application) have <b>Open</b> and, once the model is done, <b>Close</b>.
 * <p>
 * Collapsed it is a chip: a bar while something runs, the first run and how many more, and (when some runs ended) a button that
 * dismisses all the ended ones at once; a click opens the list. Hidden when the user has
 * no run. On the desktop it can be moved by its grip, and stays where the user left it (in the browser). When a run whose page is
 * gone ends, the panel of one live page of the user sends its notification.
 */
@Configurable(preConstruction = true)
public class RunCorner extends Div {

    /** The end of the model's text an entry shows. */
    static final int SHOWN_TEXT = Runs.Text.KEPT;

    @Autowired
    private Localization loc;

    @Autowired
    private User user;

    private final Div panel = new Div();
    private final Div chip = new Div();
    private final Span chipText = new Span();
    private final ProgressBar chipBar = new ProgressBar();
    private final Icon grip = Solid.GRIP_VERTICAL.create();
    private final Button toggle = new Button();
    private final Button clearFinished = new Button();
    // the click on the clear button reaches the chip too: it must not open the list
    private boolean clearing;
    private final Div list = new Div();
    private final Map<Object, Entry> entries = new LinkedHashMap<>();
    private final List<Registration> registrations = new ArrayList<>();
    private UI ui;
    // the user of this page, taken when it is attached (the refreshes run with its request scope, see RunsOnPage)
    private Long userId;
    private PageRuns runs;
    private boolean expanded;
    private int folded;
    // how many runs waited for the user at the last refresh
    private int waiting;

    /** The corner that shows the runs of the user. */
    public RunCorner() {
        addClassName(CssStyles.RUN_CORNER_ROOT);
        panel.addClassName(CssStyles.RUN_CORNER);
        panel.setVisible(false);

        grip.addClassName(CssStyles.RUN_CORNER_GRIP);
        chipBar.setIndeterminate(true);
        chipBar.addClassName(CssStyles.RUN_CORNER_BAR);
        chipText.addClassName(CssStyles.RUN_CORNER_LABEL);
        // the click on the button reaches the chip, which opens and closes the list
        toggle.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_ICON, ButtonVariant.LUMO_SMALL);
        chip.addClassName(CssStyles.RUN_CORNER_CHIP);
        // the runs that ended, dismissed at once without opening the list
        clearFinished.setIcon(Solid.XMARK.create());
        clearFinished.addThemeVariants(ButtonVariant.LUMO_TERTIARY, ButtonVariant.LUMO_ICON, ButtonVariant.LUMO_SMALL);
        clearFinished.addClickListener(_ -> {
            clearing = true;
            Runs.finishedOfUser(userId).forEach(Runs.Run::dismiss);
            refresh();
        });
        chip.add(grip, chipText, clearFinished, toggle);
        chip.addClickListener(_ -> {
            if (clearing) {
                clearing = false;
                return;
            }
            setExpanded(!expanded);
        });

        list.addClassName(CssStyles.RUN_CORNER_LIST);
        panel.add(chip, chipBar, list);
        add(panel);
    }

    @Override
    protected void onAttach(AttachEvent attachEvent) {
        super.onAttach(attachEvent);
        ui = attachEvent.getUI();
        userId = user == null ? null : user.getId();
        runs = PageRuns.of(ui);
        runs.cornerAttached(true);
        registrations.add(runs.addListener(this::refresh));
        registrations.add(RunsOnPage.listen(ui, this::refresh));
        registrations.add(RunsOnPage.listenText(ui, this::refreshText));
        registrations.add(RunsOnPage.listenEnd(ui, this::ended));
        refresh();
        // a strict modal dialog is open: the clicks would be dropped on the server and the panel would be under it in the browser
        ElementUtil.setIgnoreParentInert(getElement(), true);
        JavascriptLibrary.keepOnTopOfDialogs(getElement());
        if (!UIUtils.isPhone()) {
            JavascriptLibrary.makeDraggable(panel.getElement(), grip.getElement(), BuildInfo.current().setting("runCorner"));
        }
    }

    @Override
    protected void onDetach(DetachEvent detachEvent) {
        super.onDetach(detachEvent);
        registrations.forEach(Registration::remove);
        registrations.clear();
        if (runs != null) {
            runs.cornerAttached(false);
            runs = null;
        }
        ui = null;
    }

    private void setExpanded(boolean value) {
        expanded = value;
        refresh();
    }

    /**
     * What the panel shows: the runs of the user and the windows of this page, a window together with the run it holds its parts
     * with.
     */
    private List<Item> items() {
        List<Item> items = new ArrayList<>();
        List<PageRuns.Run> windows = runs == null ? List.of() : runs.getRuns();
        for (Runs.Run run : Runs.all()) {
            // a run started by a step of another (a translation after a generated part) is in that one's entry
            if (Runs.CONTAINER_WINDOW.equals(run.getSource()) || run.isEnded() || run.getParent() != null) {
                continue;
            }
            boolean mine = userId != null && userId.equals(run.getOwnerId()) || ui != null && run.getPage() == ui;
            if (!mine) {
                continue;
            }
            PageRuns.Run window = windows.stream().filter(w -> w.getRegistryRun() == run).findFirst().orElse(null);
            items.add(new Item(run, window));
        }
        for (PageRuns.Run window : windows) {
            boolean listed = items.stream().anyMatch(item -> item.window() == window);
            if (!listed && window.isMinimised()) {
                items.add(new Item(null, window));
            }
        }
        // what ended lately, after what runs: the user sees how the work they left went
        for (Runs.Run run : Runs.finishedOfUser(userId)) {
            // a window of this page that followed it is its entry already
            if (windows.stream().noneMatch(window -> window.getRegistryRun() == run)) {
                items.add(new Item(run, null));
            }
        }
        return items;
    }

    private void refresh() {
        List<Item> items = items();
        int nowFolded = (int) items.stream().filter(item -> item.window() != null && item.window().isMinimised()).count();
        if (nowFolded > folded) {
            // a window was just folded into the panel: show it
            expanded = true;
        }
        folded = nowFolded;
        int nowWaiting = (int) items.stream().filter(item -> item.run() != null && item.run().isWaitingForUser()).count();
        if (nowWaiting > waiting) {
            // a run waits for the user's decision: show it
            expanded = true;
        }
        waiting = nowWaiting;

        panel.setVisible(!items.isEmpty());
        if (items.isEmpty()) {
            showEntries(List.of());
            return;
        }
        boolean anyRunning = items.stream().anyMatch(Item::running);
        chipBar.setVisible(anyRunning && !expanded);
        Item first = items.stream().filter(Item::running).findFirst().orElse(items.getFirst());
        String text = first.label();
        if (items.size() > 1) {
            text += " · " + String.format(loc.getValue(L.MSG_RUN_MORE), items.size() - 1);
        }
        chipText.setText(text);
        boolean anyEnded = items.stream().anyMatch(item -> item.run() != null && item.run().isEnded() && item.window() == null);
        clearFinished.setVisible(anyEnded);
        clearFinished.setTooltipText(loc.getValue(L.LABEL_CLEAR));
        clearFinished.setAriaLabel(loc.getValue(L.LABEL_CLEAR));
        toggle.setIcon((expanded ? Solid.CHEVRON_DOWN : Solid.CHEVRON_UP).create());
        toggle.setTooltipText(loc.getValue(expanded ? L.LABEL_MINIMIZE : L.LABEL_AGENT_RUNS));
        list.setVisible(expanded);
        // closed, the entries go: opened again, their texts are followed from the end
        showEntries(expanded ? items : List.of());
    }

    /**
     * Shows the items. The entry of an item that was shown already stays in the page, so that a text the user scrolled is not put back
     * to its end when another run starts or ends.
     */
    private void showEntries(List<Item> items) {
        Map<Object, Entry> shown = new LinkedHashMap<>();
        for (Item item : items) {
            Entry entry = entries.remove(item.key());
            if (entry == null) {
                entry = new Entry(item);
            } else {
                entry.show(item);
            }
            shown.put(item.key(), entry);
        }
        entries.values().forEach(gone -> list.remove(gone.root));
        entries.clear();
        entries.putAll(shown);
        int index = 0;
        for (Entry entry : shown.values()) {
            if (index >= list.getComponentCount() || list.getComponentAt(index) != entry.root) {
                list.addComponentAtIndex(index, entry.root);
            }
            index++;
        }
    }

    /** The model wrote: only the status and the text of the entries change. */
    private void refreshText() {
        for (Entry entry : entries.values()) {
            entry.update();
        }
    }

    /**
     * A run ended: when the page that started it is gone, the page of the user that claims it first says so (the page itself says it
     * as before).
     */
    private void ended(Runs.Run run) {
        if (ui == null || run.getNotice() == null || userId == null || !Objects.equals(userId, run.getOwnerId())) {
            return;
        }
        if (run.getOutcome() == null || run.getOutcome() == Runs.Outcome.STOPPED || !pageGone(run) || !run.claimNotice()) {
            return;
        }
        Runs.Notice notice = run.getNotice();
        DesktopNotifier notifier = new DesktopNotifier(ui);
        if (run.getOutcome() == Runs.Outcome.FINISHED) {
            notifier.finished(notice.source(), notice.automatic(), notice.detail());
        } else {
            notifier.failed(notice.source(), notice.automatic(), notice.detail());
        }
    }

    private static boolean pageGone(Runs.Run run) {
        Object page = run.getPage();
        // a closed tab: its page is closing, or out of its session already
        return !(page instanceof UI started) || started.isClosing() || started.getSession() == null;
    }

    /**
     * A run of the user, a window of this page, or both.
     */
    private record Item(Runs.Run run, PageRuns.Run window) {

        Object key() {
            return run != null ? run : window;
        }

        String label() {
            return window != null ? window.getLabel() : run.getLabel();
        }

        boolean running() {
            if (window != null) {
                return window.isRunning();
            }
            return run != null && !run.isEnded() && !run.isWaitingForUser();
        }
    }

    /**
     * The entry of one item: what it does, where, how far, the end of the model's text and its buttons.
     */
    private final class Entry {
        private Item item;
        private final Div root = new Div();
        // what the entry says and its progress: a click opens its window again (the buttons are apart)
        private final Div body = new Div();
        private final Span label = new Span();
        private final Span container = new Span();
        private final Span status = new Span();
        private final Div text = new Div();
        private final ProgressBar bar = new ProgressBar();
        private final Div buttons = new Div();
        // the end of the model's text the box was given, empty while it is hidden
        private String shownText = "";

        Entry(Item item) {
            root.addClassName(CssStyles.RUN_CORNER_ENTRY);
            body.addClassName(CssStyles.RUN_CORNER_BODY);
            label.addClassName(CssStyles.RUN_CORNER_LABEL);
            container.addClassName(CssStyles.RUN_CORNER_STATUS);
            status.addClassName(CssStyles.RUN_CORNER_STATUS);
            text.addClassName(CssStyles.RUN_CORNER_TEXT);
            text.setVisible(false);
            bar.setIndeterminate(true);
            buttons.addClassName(CssStyles.RUN_CORNER_BUTTONS);
            body.add(label, container, status, text, bar);
            body.addClickListener(_ -> {
                Runnable open = opener();
                if (open != null) {
                    open.run();
                }
            });
            root.add(body, buttons);
            show(item);
        }

        /** Shows the item as it is now; the box of the text stays, with where the user scrolled it. */
        void show(Item item) {
            this.item = item;
            Runs.Run run = item.run();
            label.setText(item.label());
            boolean named = run != null && run.getContainerName() != null && !item.label().contains(run.getContainerName());
            container.setText(named ? run.getContainerName() : "");
            container.setVisible(named);
            bar.setVisible(item.running() && (run == null || !run.isHolding()));
            body.setClassName(CssStyles.CURSOR_POINTER, opener() != null);
            fillButtons();
            update();
        }

        /**
         * What a click on the entry opens: the folded window of this page, or the result of a run that waits for the user; null
         * when there is nothing to open.
         */
        private Runnable opener() {
            PageRuns.Run window = item.window();
            Runs.Run run = item.run();
            if (window != null && window.isMinimised()) {
                return window::open;
            }
            if (window == null && run != null && run.getOnOpen() != null) {
                return () -> {
                    Runnable open = run.getOnOpen();
                    if (open != null) {
                        open.run();
                    }
                };
            }
            return null;
        }

        private void fillButtons() {
            buttons.removeAll();
            PageRuns.Run window = item.window();
            Runs.Run run = item.run();
            if (window != null && window.isMinimised()) {
                Button open = new Button(loc.getValue(L.LABEL_OPEN), _ -> window.open());
                open.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_PRIMARY);
                buttons.add(open);
            } else if (window == null && run != null && run.getOnOpen() != null) {
                // a result waits for the user (Review), or the run can be shown (Open): it opens in this page
                Button review = new Button(loc.getValue(run.isWaitingForUser() ? L.LABEL_REVIEW : L.LABEL_OPEN), _ -> {
                    Runnable open = run.getOnOpen();
                    if (open != null) {
                        open.run();
                    }
                });
                review.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_PRIMARY);
                buttons.add(review);
            }
            if (run != null && run.isEnded()) {
                Button close = new Button(loc.getValue(L.LABEL_CLOSE), _ -> run.dismiss());
                close.addThemeVariants(ButtonVariant.LUMO_SMALL);
                buttons.add(close);
            } else if (item.running() || run != null && run.isWaitingForUser()) {
                if (run != null && (run.canPause() || run.isHolding())) {
                    // a pause lets the step in hand finish and holds the next one
                    boolean resumes = run.isPaused() || run.isHolding();
                    Button pause = new Button(loc.getValue(resumes ? L.LABEL_RESUME : L.LABEL_PAUSE), _ -> {
                        if (run.isPaused() || run.isHolding()) {
                            run.resume();
                        } else {
                            run.pause();
                        }
                    });
                    pause.addThemeVariants(ButtonVariant.LUMO_SMALL);
                    if (!resumes) {
                        pause.setTooltipText(loc.getValue(L.HELP_RUN_PAUSE));
                    }
                    buttons.add(pause);
                }
                boolean stoppable = window != null || run.canStop();
                if (stoppable) {
                    Button stop = new Button(loc.getValue(L.LABEL_STOP), _ -> {
                        // the run of the registry first: a window that is a part of a bigger run stops all of it
                        if (run != null && run.canStop()) {
                            run.stop();
                        } else if (window != null) {
                            window.stop();
                        }
                    });
                    stop.addThemeVariants(ButtonVariant.LUMO_SMALL, ButtonVariant.LUMO_ERROR);
                    stop.setEnabled(run == null || !run.isStopping());
                    buttons.add(stop);
                }
            } else if (window != null) {
                Button close = new Button(loc.getValue(L.LABEL_CLOSE), _ -> window.close());
                close.addThemeVariants(ButtonVariant.LUMO_SMALL);
                buttons.add(close);
            }
        }

        void update() {
            Runs.Run run = item.run();
            String shown = "";
            String state;
            if (run == null) {
                state = loc.getValue(item.running() ? L.MSG_RUN_WORKING : L.MSG_RUN_WAITS_FOR_YOU);
            } else if (run.isEnded()) {
                state = loc.getValue(switch (run.getOutcome() == null ? Runs.Outcome.FINISHED : run.getOutcome()) {
                    case FINISHED -> L.ENUM_JOB_STATUS_COMPLETED;
                    case FAILED -> L.ENUM_JOB_STATUS_FAILED;
                    case STOPPED -> L.ENUM_JOB_STATUS_CANCELLED;
                }) + " · " + JobFormat.duration(run.getStarted(), run.getEnded());
            } else {
                Runs.Text written = run.getText();
                String answer = written.getAnswer();
                String reasoning = written.getReasoning();
                if (run.isStopping()) {
                    state = loc.getValue(L.MSG_RUN_STOPPING);
                } else if (run.isHolding()) {
                    state = pausedState(loc, run);
                } else if (run.isPaused()) {
                    state = loc.getValue(L.MSG_RUN_PAUSING);
                } else if (run.isWaitingForUser() || item.window() != null && !item.window().isRunning()) {
                    state = loc.getValue(L.MSG_RUN_WAITS_FOR_YOU);
                } else if (written.getWaiting() > 0) {
                    state = String.format(loc.getValue(L.MSG_WAITING_FOR_MODEL_AHEAD), written.getWaiting());
                } else if (!answer.isEmpty()) {
                    state = loc.getValue(L.MSG_RUN_WRITING);
                } else if (!reasoning.isEmpty()) {
                    state = loc.getValue(L.MSG_RUN_THINKING);
                } else {
                    state = loc.getValue(L.MSG_RUN_WORKING);
                }
                shown = tail(answer.isEmpty() ? reasoning : answer);
                state += " · " + JobFormat.duration(run.getStarted(), null);
            }
            status.setText(state);
            text.setVisible(!shown.isEmpty());
            if (!shown.isEmpty() && !shown.equals(shownText)) {
                JavascriptLibrary.showLiveText(text.getElement(), shown, shownText.isEmpty());
            }
            shownText = shown;
        }
    }

    /** What a run whose work holds at its pause says: until when it waits. */
    public static String pausedState(Localization loc, Runs.Run run) {
        Instant at = run.getResumesAt();
        return at == null ? loc.getValue(L.MSG_RUN_PAUSED) : String.format(loc.getValue(L.MSG_RUN_PAUSED_UNTIL), JobFormat.time(at));
    }

    static String tail(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.strip();
        return trimmed.length() <= SHOWN_TEXT ? trimmed : "…" + trimmed.substring(trimmed.length() - SHOWN_TEXT);
    }

    // for the tests

    /** The panel, for tests. */
    public Div panelForTest() {
        return panel;
    }

    Div chipForTest() {
        return chip;
    }

    /** The ends of the models' texts the entries show, for tests: the browser has them, not the components. */
    public List<String> shownTextsForTest() {
        return entries.values().stream().map(entry -> entry.shownText).toList();
    }

   /** Whether the panel is expanded, for tests. */
   public boolean isExpandedForTest() {
        return expanded;
    }

   /** Expands or collapses the panel, for tests. */
   public void setExpandedForTest(boolean value) {
        setExpanded(value);
    }

    /** What the listeners do in a page with a session (a test page has none). */
    public void refreshForTest() {
        refresh();
    }

   /** Handles the end of a run, for tests. */
   public void endedForTest(Runs.Run run) {
        ended(run);
    }
}
