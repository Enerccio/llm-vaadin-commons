package com.github.enerccio.llm.commons.bound;

import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.ui.workspace.BaseWorkspace;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinSession;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.context.request.RequestAttributes;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class SessionInformation {
	// written on login (request thread), read by the session watcher and runForUsers threads
	public volatile UI mainUi;
	public volatile HttpSession boundSession;
	public volatile VaadinSession boundVaadinSession;
	public volatile User boundUser;
	public volatile RequestAttributes accessAttributes;
	public volatile boolean initialized = false;
	public final Set<SessionCloseListener> sessionCloseListeners = ConcurrentHashMap.newKeySet();

	public UI getUI(Class<?> workspaceClazz, ApplicationPoint applicationPoint) {
		if (boundVaadinSession == null)
			return null;

		for (UI ui : boundVaadinSession.getUIs()) {
			if (applicationPoint.getUIs().containsKey(ui)) {
				BaseWorkspace workspace = applicationPoint.getUIs().get(ui);
				if (workspaceClazz.isAssignableFrom(workspace.getClass()))
					return ui;
			}
		}

		return null;
	}

	public BaseWorkspace getWorkspace(Class<?> workspaceClazz, ApplicationPoint applicationPoint) {
		UI ui = getUI(workspaceClazz, applicationPoint);

		if (ui != null)
			return applicationPoint.getUIs().get(ui);

		return null;
	}

}