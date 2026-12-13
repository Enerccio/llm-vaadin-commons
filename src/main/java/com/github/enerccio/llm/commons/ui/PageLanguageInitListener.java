package com.github.enerccio.llm.commons.ui;

import com.vaadin.flow.server.ServiceInitEvent;
import com.vaadin.flow.server.VaadinServiceInitListener;

/**
 * Gives every UI of the application the language of its interface after each navigation ({@link PageLanguage}). Found by
 * Vaadin through {@code META-INF/services}, so an application needs no code of its own.
 */
public class PageLanguageInitListener implements VaadinServiceInitListener {

    @Override
    public void serviceInit(ServiceInitEvent event) {
        event.getSource().addUIInitListener(init -> init.getUI().addAfterNavigationListener(_ -> PageLanguage.sync(init.getUI())));
    }
}
