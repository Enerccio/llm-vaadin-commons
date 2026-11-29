package com.github.enerccio.llm.commons.ui.dialogs;

import com.vaadin.flow.component.UI;

import java.util.HashSet;
import java.util.Set;

/** Pushes a UI unless the thread is already pushing it (a push that triggers another one). */
public final class UIPushGuard {

    private static final ThreadLocal<Set<UI>> currentlyPushingUis = ThreadLocal.withInitial(HashSet::new);

    private UIPushGuard() {

    }

    /** Pushes the UI, nothing when this thread is already pushing it. */
    public static void push(UI ui) {
        if (!currentlyPushingUis.get().contains(ui)) {
            currentlyPushingUis.get().add(ui);
            try {
                ui.push();
            } finally {
                currentlyPushingUis.get().remove(ui);
            }
        }
    }

}
