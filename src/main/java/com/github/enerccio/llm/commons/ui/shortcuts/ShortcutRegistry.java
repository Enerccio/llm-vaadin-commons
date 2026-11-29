package com.github.enerccio.llm.commons.ui.shortcuts;

import com.github.enerccio.llm.commons.loc.L;

import java.util.*;

/**
 * The actions that can be bound to a key: the platform's own (the tabs of the dock), the application's, which it registers
 * when it starts (the ones of the menu items are added by the menu registry), and the ones extensions register (and
 * unregister in {@code onExtensionUnload}). The key bindings table of the user settings lists them in the order of registration.
 */
public final class ShortcutRegistry {

    private static final Map<String, ShortcutAction> ACTIONS = new LinkedHashMap<>();

    static {
        register(new ShortcutAction(ShortcutActions.DOCK_NEXT_TAB, loc -> loc.getValue(L.LABEL_NEXT_TAB), "Alt+PageDown", null));
        register(new ShortcutAction(ShortcutActions.DOCK_PREVIOUS_TAB, loc -> loc.getValue(L.LABEL_PREVIOUS_TAB), "Alt+PageUp", null));
    }

    private ShortcutRegistry() {
    }

    /**
     * Adds the action; one with the same id is replaced.
     */
    public static synchronized void register(ShortcutAction action) {
        ACTIONS.put(action.getId(), action);
    }

    /** Removes the action. */
    public static synchronized void unregister(String id) {
        ACTIONS.remove(id);
    }

    /** The action of the id, {@code null} when there is none. */
    public static synchronized ShortcutAction get(String id) {
        return ACTIONS.get(id);
    }

    /**
     * A copy of the registered actions in the order of registration.
     */
    public static synchronized List<ShortcutAction> getActions() {
        return new ArrayList<>(ACTIONS.values());
    }

    /** The ids of every action. */
    public static synchronized Collection<String> getIds() {
        return new ArrayList<>(ACTIONS.keySet());
    }
}
