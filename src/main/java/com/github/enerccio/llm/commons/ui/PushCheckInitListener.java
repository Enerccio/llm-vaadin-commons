package com.github.enerccio.llm.commons.ui;

import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.VaadinServiceInitListener;

/** Gives every page a {@link PushCheck}. Found by Vaadin through {@code META-INF/services}, so an application needs no code of its own. */
public class PushCheckInitListener implements VaadinServiceInitListener {

    @Override
    public void serviceInit(ServiceInitEvent event) {
        // after the first navigation: the push of the application's shell (@Push) is applied only after the listeners of a new page
        event.getSource().addUIInitListener(init -> init.getUI().addAfterNavigationListener(_ -> PushCheck.install(init.getUI())));
    }
}
