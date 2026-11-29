package com.github.enerccio.llm.commons.bound;

import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.ui.workspace.BaseWorkspace;
import com.vaadin.flow.component.UI;

import java.util.concurrent.ConcurrentHashMap;

/** The open pages of the application (Vaadin UIs) with their workspace and user, an application wide bean. */
public class ApplicationPoint {

    protected final ConcurrentHashMap<UI, BaseWorkspace> uis;
    protected final ConcurrentHashMap<UI, User> uiUsers;

    /** An application point with no pages. */
    public ApplicationPoint() {
        uis = new ConcurrentHashMap<>();
        uiUsers = new ConcurrentHashMap<>();
    }

    /**
     * Registers the UI with its workspace (may be null) and user; the entries are removed when the UI is detached,
     * otherwise the closed UIs would stay referenced forever.
     */
    public void register(UI ui, BaseWorkspace workspace, User user) {
        if (workspace != null)
            uis.put(ui, workspace);
        uiUsers.put(ui, user);
        ui.addDetachListener(_ -> {
            uis.remove(ui);
            uiUsers.remove(ui);
        });
    }

    /** The workspace of every open page that has one. */
    public ConcurrentHashMap<UI, BaseWorkspace> getUIs() {
        return uis;
    }

    /** The user of every open page. */
    public ConcurrentHashMap<UI, User> getUiUsers() {
        return uiUsers;
    }
}
