package com.github.enerccio.llm.commons.ui;

import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;
import com.vaadin.flow.dom.DisabledUpdateMode;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.shared.communication.PushMode;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Notices that the push connection of a page is dead and has it opened again.
 * <p>
 * A connection can end without the browser being told: the computer slept, the network changed, a router or a proxy forgot an idle
 * connection. The page then looks connected and its clicks still work (they are requests of their own), but it gets no change made by
 * another thread. A window that is disabled until a worker thread enables it stays disabled, and nothing in it can be clicked to make the
 * request that would bring the missed changes.
 * <p>
 * So the page asks now and then for an answer <i>over the push connection</i> ({@link JavascriptLibrary#watchPush}): when it is shown
 * again, when the network is back, when it is used after a pause, and once a minute while it is visible. Without an answer it has the push
 * switched off and on here, which closes the dead connection on both sides and opens a new one; Vaadin sends the page what it missed.
 * The questions are heard also while the page is disabled or behind a modal window.
 */
public final class PushCheck {

    static final String ASK = "llmc-push-ask";
    static final String LOST = "llmc-push-lost";
    static final String AGAIN = "llmc-push-again";

    private static final String NUMBER = "event.detail";
    /** The answer comes after the request that asked: in the answer of that request it would prove nothing. */
    private static final long ANSWER_MILLIS = 250;

    private static final ScheduledExecutorService LATER = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "Push check");
        thread.setDaemon(true);
        return thread;
    });

    private final UI ui;
    private final Consumer<Runnable> later;
    // the mode to go back to while the push is switched off, null while it is on
    private PushMode switchedOff;

    PushCheck(UI ui, Consumer<Runnable> later) {
        this.ui = ui;
        this.later = later;
    }

    /** Watches the push connection of the page, once; nothing when the application uses no push. */
    public static void install(UI ui) {
        if (ComponentUtil.getData(ui, PushCheck.class) == null && ui.getPushConfiguration().getPushMode().isEnabled()) {
            PushCheck check = new PushCheck(ui, task -> LATER.schedule(task, ANSWER_MILLIS, TimeUnit.MILLISECONDS));
            ComponentUtil.setData(ui, PushCheck.class, check);
            check.listen();
        }
    }

    void listen() {
        on(ASK, this::answer);
        on(LOST, _ -> switchOff());
        on(AGAIN, _ -> switchOn());
        JavascriptLibrary.watchPush(ui.getElement());
    }

    private void on(String event, Consumer<DomEvent> listener) {
        ui.getElement().addEventListener(event, listener::accept).addEventData(NUMBER)
                .setDisabledUpdateMode(DisabledUpdateMode.ALWAYS).allowInert();
    }

    private void answer(DomEvent event) {
        // the page went away between switching off and on
        switchOn();
        int number = event.getEventData().path(NUMBER).asInt();
        later.accept(() -> {
            try {
                ui.access(() -> {
                    JavascriptLibrary.pushArrived(ui.getElement(), number);
                    UIPushGuard.push(ui);
                });
            } catch (UIDetachedException e) {
                // the page is gone
            }
        });
    }

    private void switchOff() {
        PushMode mode = ui.getPushConfiguration().getPushMode();
        if (switchedOff == null && mode.isEnabled()) {
            switchedOff = mode;
            ui.getPushConfiguration().setPushMode(PushMode.DISABLED);
        }
    }

    private void switchOn() {
        if (switchedOff != null) {
            ui.getPushConfiguration().setPushMode(switchedOff);
            switchedOff = null;
        }
    }
}
