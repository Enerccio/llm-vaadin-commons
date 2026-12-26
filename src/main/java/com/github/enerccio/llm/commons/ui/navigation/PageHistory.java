package com.github.enerccio.llm.commons.ui.navigation;

import com.github.enerccio.llm.commons.ui.JavascriptLibrary;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.ModalityMode;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.page.History;
import com.vaadin.flow.router.Location;
import com.vaadin.flow.router.QueryParameters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The browser's Back and Forward inside a page of one route: each view the user goes to is a step of the browser's
 * history with an address of its own ({@code ?view=diary&day=2026-01-02}), and so is each open dialog.
 * <p>
 * The page implements {@link View}, starts the history once it is built ({@link #start}) and says when the user went
 * somewhere ({@link #changed}). Dialogs need nothing: every modal {@link Dialog} of the page is a step while it is
 * open, and Back closes it as Esc would (one that Esc does not close stays; one with a close listener is asked).
 * Windows that are not modal stand beside the views and are no steps. Forward does not open a closed dialog again.
 * <p>
 * The browser has moved already when the server hears of Back, so a page that stays (unsaved changes) moves the browser
 * to its step again. The server knows the browser's steps only as far as it made them itself; where it does not (after
 * a reload), it makes a new step instead of going to an old one.
 */
public final class PageHistory {

    private static final Logger log = LoggerFactory.getLogger(PageHistory.class);

    /** The address' parameter with the number of open dialogs; a view must not use it. */
    static final String DIALOG = "dialog";

    /** A move of the browser the server asked for is not waited for longer: it was lost. */
    private static final long LOST_AFTER_MS = 3000;

    /** The page whose views are the steps. */
    public interface View {

        /**
         * Where the page is, as the parameters of its address: empty for where it starts. Two places the user can go
         * between must differ, and {@link #show} must find the place again from them, also after a reload.
         */
        Map<String, String> location();

        /**
         * Runs {@code then} when the page may leave where it is for the target. It may ask the user in a dialog first;
         * when that closes and {@code then} did not run, the page stays.
         */
        default void leave(Map<String, String> target, Runnable then) {
            then.run();
        }

        /**
         * Goes to a place. The parameters come from the address, which the user can edit: whatever they name must be
         * checked like any other input. A place that is not there any more shows the nearest one.
         */
        void show(Map<String, String> location);
    }

    /** How the page came to where it is. */
    public enum Change {
        /** The user went somewhere: a new step. */
        OPEN,
        /** The user went back up (an arrow to the list): the browser goes back when it came from there, else a new step. */
        BACK,
        /** The same place under another address (a new object got its id): the step is replaced. */
        REPLACE
    }

    /** What moves the browser; a test has its own. */
    interface Browser {
        void push(Step step);

        void replace(Step step);

        void go(int steps, Step from);

        /** Runs {@code then} when the browser stands on the step for good, after a move it has reported. */
        void settled(Step at, Runnable then);
    }

    /** A step of the browser: a view and the number of dialogs open over it. */
    record Step(Map<String, String> view, int dialogs) {
    }

    /** The browser moved, and the page has not left yet for its step. */
    private static final class Leaving {
        private int index;
        private final Step from;

        private Leaving(int index, Step from) {
            this.index = index;
            this.from = from;
        }
    }

    private final UI ui;
    private Browser browser;
    private View view;
    private Component root;
    private String path = "";
    private History.HistoryStateChangeHandler previous;
    private final History.HistoryStateChangeHandler handler = this::browserMoved;
    private boolean watching;

    // the steps of the browser known here, and the one it is on
    private List<Step> steps = new ArrayList<>();
    private int index;
    // the step the browser was sent to and has not reported yet
    private Step awaited;
    private long awaitedSince;
    // the browser reported the move, which the router may still undo and make again; 0 when it is done
    private long settlingSince;
    private Leaving leaving;
    private Change change;
    private boolean showing;
    private boolean scheduled;

    private PageHistory(UI ui) {
        this.ui = ui;
        this.browser = new PageBrowser();
    }

    /** The history of the page. */
    public static PageHistory of(UI ui) {
        PageHistory history = ComponentUtil.getData(ui, PageHistory.class);
        if (history == null) {
            history = new PageHistory(ui);
            ComponentUtil.setData(ui, PageHistory.class, history);
        }
        return history;
    }

    /** {@link #changed(Change)} of the current page; nothing without a page or before {@link #start}. */
    public static void changed(Change change) {
        UI current = UI.getCurrent();
        PageHistory history = current == null ? null : ComponentUtil.getData(current, PageHistory.class);
        if (history != null) {
            history.viewChanged(change);
        }
    }

    /**
     * Starts the history and goes to the place in the address the page was opened with, before the response is sent: a
     * page that logs in by itself is built before the router has told the address.
     *
     * @param view the page
     * @param root its component: while it is not attached (another route is shown), the browser's moves are the router's
     *             and neither a change of the page nor a dialog makes or changes a step
     */
    public void start(View view, Component root) {
        ui.beforeClientResponse(ui, _ -> start(view, root, ui.getActiveViewLocation()));
    }

    void start(View view, Component root, Location location) {
        this.view = view;
        this.root = root;
        path = location.getPath();
        steps = new ArrayList<>(List.of(step(location)));
        index = 0;
        awaited = null;
        settlingSince = 0;
        leaving = null;
        change = null;
        install();
        if (!watching) {
            watching = true;
            // a modal dialog makes the rest of the page inert, this event has to come through
            ui.getElement().addEventListener("llmc-dialogs", _ -> {
                install();
                sync();
            }).allowInert();
        }
        JavascriptLibrary.watchDialogs(ui.getElement());
        Map<String, String> asked = steps.getFirst().view();
        if (!asked.isEmpty() && !asked.equals(view.location())) {
            show(asked);
        }
        later();
    }

    /** For tests: the browser is this one. */
    void setBrowser(Browser browser) {
        this.browser = browser;
    }

    /** The page is somewhere else; several calls in one request are one step. */
    private void viewChanged(Change how) {
        if (view == null || showing || !shown()) {
            return;
        }
        // going somewhere weighs more than what follows from it
        if (change == null || how != Change.REPLACE) {
            change = how;
        }
        later();
    }

    /** Whether the page is the one in the browser: while another route is shown, the history is the router's. */
    private boolean shown() {
        return root != null && root.isAttached();
    }

    /** The router sets its own handler when the page is first reported, which may be after the start. */
    private void install() {
        History history = ui.getPage().getHistory();
        if (history.getHistoryStateChangeHandler() != handler) {
            previous = history.getHistoryStateChangeHandler();
            history.setHistoryStateChangeHandler(handler);
        }
    }

    private void browserMoved(History.HistoryStateChangeEvent event) {
        if (!event.getLocation().getPath().equals(path) || !shown()) {
            if (previous != null) {
                previous.onHistoryStateChange(event);
            }
            return;
        }
        moved(step(event.getLocation()));
    }

    /** The browser is on the step now. */
    void moved(Step to) {
        boolean known = true;
        if (awaited != null) {
            known = to.equals(awaited);
            awaited = null;
            if (known) {
                settle();
                return;
            }
        }
        if (isSettling() && to.equals(steps.get(index))) {
            // the same move, reported again
            return;
        }
        settlingSince = 0;
        Leaving from = new Leaving(known ? index : -1, steps.get(index));
        int found = known ? find(to) : -1;
        if (found >= 0) {
            index = found;
        } else {
            steps = new ArrayList<>(List.of(to));
            index = 0;
            from.index = -1;
        }
        if (leaving != null) {
            // the page still asks whether to leave: it leaves for this step then
            if (found < 0) {
                leaving.index = -1;
            }
            later();
            return;
        }
        if (!openDialogs().isEmpty()) {
            closeDialogs(to.dialogs());
            if (openDialogs().size() > to.dialogs()) {
                returnTo(from);
                return;
            }
            boolean onlyDialogs = from.index >= 0
                    ? found < from.index && found >= from.index - from.from.dialogs()
                    : to.view().equals(from.from.view());
            if (onlyDialogs) {
                later();
                return;
            }
        }
        if (!to.view().equals(view.location())) {
            leaving = from;
            view.leave(to.view(), () -> {
                if (leaving == from) {
                    leaving = null;
                    show(steps.get(index).view());
                    later();
                }
            });
        }
        later();
    }

    /**
     * The router reports a move of the browser before it is made: it takes the move back, asks the server and makes it
     * again after the answer. A step made in between would end up on the wrong side of it.
     */
    private void settle() {
        long since = System.currentTimeMillis();
        settlingSince = since;
        browser.settled(steps.get(index), () -> {
            if (settlingSince == since) {
                settlingSince = 0;
                later();
            }
        });
    }

    private boolean isSettling() {
        return settlingSince != 0 && System.currentTimeMillis() - settlingSince < LOST_AFTER_MS;
    }

    private void show(Map<String, String> location) {
        showing = true;
        try {
            view.show(location);
        } finally {
            showing = false;
        }
        change = Change.REPLACE;
    }

    /** The page stays: the browser goes to its step again, or gets it as a new one when it is not known where that is. */
    private void returnTo(Leaving from) {
        if (from.index >= 0 && from.index < steps.size() && steps.get(from.index).equals(from.from)) {
            if (from.index != index) {
                go(from.index);
            }
        } else {
            change = Change.OPEN;
        }
        later();
    }

    /** The step's place beside the current one, else its only one; -1 when that can not be told. */
    private int find(Step to) {
        boolean before = index > 0 && steps.get(index - 1).equals(to);
        boolean after = index + 1 < steps.size() && steps.get(index + 1).equals(to);
        if (before != after) {
            return before ? index - 1 : index + 1;
        }
        int first = steps.indexOf(to);
        return first == steps.lastIndexOf(to) ? first : -1;
    }

    /** Before the response is sent, when everything of the request is done. */
    private void later() {
        if (scheduled) {
            return;
        }
        scheduled = true;
        // twice: a dialog opened in this request gets its place in the page in the same way
        ui.beforeClientResponse(ui, _ -> ui.beforeClientResponse(ui, _ -> {
            scheduled = false;
            sync();
        }));
    }

    /** Brings the browser to where the page is. One move at a time: the next one follows when the browser reports it. */
    void sync() {
        if (view == null || !shown() || awaited != null && System.currentTimeMillis() - awaitedSince < LOST_AFTER_MS
                || isSettling()) {
            return;
        }
        awaited = null;
        settlingSince = 0;
        int dialogs = openDialogs().size();
        if (leaving != null) {
            if (dialogs > 0) {
                // asking
                return;
            }
            Leaving from = leaving;
            leaving = null;
            returnTo(from);
            return;
        }
        Step now = steps.get(index);
        Step wanted = new Step(new LinkedHashMap<>(view.location()), dialogs);
        if (wanted.equals(now)) {
            change = null;
            return;
        }
        if (wanted.view().equals(now.view())) {
            if (dialogs < now.dialogs()) {
                int target = index - (now.dialogs() - dialogs);
                if (target >= 0 && steps.get(target).equals(wanted)) {
                    go(target);
                } else {
                    replace(wanted);
                }
            } else {
                pushDialogs(now.dialogs(), wanted);
            }
            return;
        }
        if (now.dialogs() > 0) {
            // the dialogs' steps go first, then the view's step is made
            int base = index - now.dialogs();
            if (base >= 0 && steps.get(base).equals(new Step(now.view(), 0))) {
                go(base);
                return;
            }
        }
        Step place = new Step(wanted.view(), 0);
        Change how = now.dialogs() > 0 ? Change.REPLACE : change;
        change = null;
        if (how == Change.BACK && index > 0 && steps.get(index - 1).equals(place)) {
            go(index - 1);
            return;
        }
        if (how == null || how == Change.REPLACE) {
            replace(place);
        } else {
            push(place);
        }
        pushDialogs(0, wanted);
    }

    private void pushDialogs(int from, Step wanted) {
        for (int open = from + 1; open <= wanted.dialogs(); open++) {
            push(new Step(wanted.view(), open));
        }
    }

    private void push(Step step) {
        steps = new ArrayList<>(steps.subList(0, index + 1));
        steps.add(step);
        index++;
        browser.push(step);
    }

    private void replace(Step step) {
        steps.set(index, step);
        browser.replace(step);
    }

    private void go(int target) {
        awaited = steps.get(target);
        awaitedSince = System.currentTimeMillis();
        int by = target - index;
        Step from = steps.get(index);
        index = target;
        browser.go(by, from);
    }

    /** The modal dialogs open in the page, the top one last. */
    private List<Dialog> openDialogs() {
        List<Dialog> found = new ArrayList<>();
        collect(ui, found);
        return found;
    }

    /** A dialog opened over a modal one is attached inside that one. */
    private static void collect(Component parent, List<Dialog> found) {
        parent.getChildren().filter(Dialog.class::isInstance).map(Dialog.class::cast)
                .filter(Dialog::isOpened).forEach(dialog -> {
                    if (dialog.getModality() != ModalityMode.MODELESS) {
                        found.add(dialog);
                    }
                    collect(dialog, found);
                });
    }

    /** Closes dialogs from the top until so many are left, as Esc would; stops at one that stays or asks. */
    private void closeDialogs(int left) {
        List<Dialog> open = openDialogs();
        while (open.size() > left) {
            Dialog top = open.getLast();
            if (!top.isCloseOnEsc()) {
                return;
            }
            if (hasCloseListener(top)) {
                ComponentUtil.fireEvent(top, new Dialog.DialogCloseActionEvent(top, true));
            } else {
                top.close();
            }
            List<Dialog> after = openDialogs();
            if (after.size() >= open.size()) {
                return;
            }
            open = after;
        }
    }

    /** Whether the dialog closes itself on Esc ({@link Dialog#addDialogCloseActionListener}); Vaadin does not tell. */
    private static boolean hasCloseListener(Dialog dialog) {
        try {
            Method hasListener = Component.class.getDeclaredMethod("hasListener", Class.class);
            hasListener.setAccessible(true);
            return (boolean) hasListener.invoke(dialog, Dialog.DialogCloseActionEvent.class);
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.warn("Cannot tell whether {} has a close listener", dialog.getClass().getName(), e);
            return false;
        }
    }

    static Step step(Location location) {
        Map<String, String> parameters = new LinkedHashMap<>();
        int dialogs = 0;
        for (Map.Entry<String, List<String>> parameter : location.getQueryParameters().getParameters().entrySet()) {
            String value = parameter.getValue().isEmpty() ? "" : parameter.getValue().getFirst();
            if (parameter.getKey().equals(DIALOG)) {
                dialogs = value.matches("[1-9]\\d?") ? Integer.parseInt(value) : 0;
            } else {
                parameters.put(parameter.getKey(), value);
            }
        }
        return new Step(parameters, dialogs);
    }

    static Location location(String path, Step step) {
        Map<String, String> parameters = new LinkedHashMap<>(step.view());
        if (step.dialogs() > 0) {
            parameters.put(DIALOG, String.valueOf(step.dialogs()));
        }
        return new Location(path, QueryParameters.simple(parameters));
    }

    /** The browser of the page. */
    private final class PageBrowser implements Browser {
        @Override
        public void push(Step step) {
            ui.getPage().getHistory().pushState(null, location(path, step));
        }

        @Override
        public void replace(Step step) {
            ui.getPage().getHistory().replaceState(null, location(path, step));
        }

        @Override
        public void go(int steps, Step from) {
            JavascriptLibrary.goInHistory(ui.getElement(), steps,
                    location(path, from).getQueryParameters().getQueryString());
        }

        @Override
        public void settled(Step at, Runnable then) {
            JavascriptLibrary.whenInHistory(ui.getElement(), location(path, at).getQueryParameters().getQueryString(), then);
        }
    }
}
