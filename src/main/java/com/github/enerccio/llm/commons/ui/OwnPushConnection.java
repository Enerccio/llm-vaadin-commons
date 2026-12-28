package com.github.enerccio.llm.commons.ui;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.communication.AtmospherePushConnection;
import org.atmosphere.cpr.AtmosphereResource;
import org.atmosphere.cpr.AtmosphereResourceEvent;
import org.atmosphere.cpr.AtmosphereResourceEventListenerAdapter;

/**
 * The push connection of a page, which is lost only when it is itself lost.
 * <p>
 * Vaadin finds the page of a connection that ended by the page's number in its session. Numbers start anew in a new session, so a tab that was
 * open before a restart of the server, or before a logout, comes back with the number of another tab that is new. Its connection is refused,
 * and the end of it is told to the connection of the new tab, which would then get no changes from other threads until its next request. Here
 * such a report changes nothing: the connection watches its own resource.
 */
public class OwnPushConnection extends AtmospherePushConnection {

    /** The connection this thread is closing: the loss it reports then is its own, before the resource is closed. */
    private static final ThreadLocal<OwnPushConnection> closing = new ThreadLocal<>();

    public OwnPushConnection(UI ui) {
        super(ui);
    }

    @Override
    public void connect(AtmosphereResource resource) {
        super.connect(resource);
        // called after Vaadin's own listener, which reports to connectionLost()
        resource.addEventListener(new AtmosphereResourceEventListenerAdapter() {
            @Override
            public void onDisconnect(AtmosphereResourceEvent event) {
                lost(resource);
            }

            @Override
            public void onClose(AtmosphereResourceEvent event) {
                lost(resource);
            }

            @Override
            public void onThrowable(AtmosphereResourceEvent event) {
                lost(resource);
            }
        });
    }

    @Override
    public void disconnect() {
        OwnPushConnection before = closing.get();
        closing.set(this);
        try {
            super.disconnect();
        } finally {
            if (before == null) {
                closing.remove();
            } else {
                closing.set(before);
            }
        }
    }

    @Override
    public void connectionLost() {
        AtmosphereResource own = getResource();
        if (own == null || own.isCancelled() || own.isResumed() || closing.get() == this) {
            super.connectionLost();
        }
    }

    private void lost(AtmosphereResource resource) {
        VaadinSession session = getUI().getSession();
        if (session == null) {
            lostNow(resource);
            return;
        }
        session.lock();
        try {
            lostNow(resource);
        } finally {
            session.unlock();
        }
    }

    private void lostNow(AtmosphereResource resource) {
        // the page may have a newer connection already
        if (getResource() == resource) {
            super.connectionLost();
        }
    }
}
