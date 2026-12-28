package com.github.enerccio.llm.commons.ui;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.communication.PushConnection;
import com.vaadin.flow.server.communication.PushConnectionFactory;

/**
 * Gives every page an {@link OwnPushConnection}. Found by Vaadin through {@code META-INF/services}, so an application needs no code of its own.
 */
public class OwnPushConnectionFactory implements PushConnectionFactory {

    @Override
    public PushConnection apply(UI ui) {
        return new OwnPushConnection(ui);
    }
}
