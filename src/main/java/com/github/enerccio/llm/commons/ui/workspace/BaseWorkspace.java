package com.github.enerccio.llm.commons.ui.workspace;

import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.github.enerccio.llm.commons.ui.Restorable;
import com.vaadin.flow.component.Component;

/**
 * The top-level layout of a page after the login, what the platform knows of it: it is built, refreshed, locked while
 * something has unsaved changes, and keeps its state for the next visit. The application implements it with the layout of its own pages.
 */
public interface BaseWorkspace extends Restorable, LLMInteract {


    /** Builds the component of the workspace. */
    Component create() throws Exception;

    /**
     * Refreshes all parts of the workspace.
     */
    void refresh() throws Exception;

    /**
     * Locks the navigation (other tabs, admin and logout) while the active part has unsaved changes.
     */
    void setNavigationLocked(boolean locked);

    /** Whether the navigation is locked, see {@link #setNavigationLocked}. */
    boolean isNavigationLocked();

    /**
     * Stores the state of the workspace into the user settings. The parts call it after the user did something worth
     * coming back to (navigated to a part, opened an object, changed a filter); it does nothing while the old state is
     * being restored and when the state did not change.
     */
    void autosave();

    /**
     * Restores the state stored by {@link #autosave()} (after {@link #create()}) and turns the autosave on.
     */
    void restoreAutosaved();

    /** The logout action, {@code null} when there is none. */
    Runnable getOnLogout();

    /**
     * Sets the logout action; the logout button is only shown when it is set before {@link #create()}.
     */
    void setOnLogout(Runnable onLogout);

}
