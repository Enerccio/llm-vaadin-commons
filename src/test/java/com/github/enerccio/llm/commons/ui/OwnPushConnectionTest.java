package com.github.enerccio.llm.commons.ui;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.communication.PushConnectionFactory;
import org.atmosphere.cpr.AtmosphereResource;
import org.atmosphere.cpr.AtmosphereResourceEventListener;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link OwnPushConnection}: only the end of its own connection disconnects a page, not the end of one that was refused. */
class OwnPushConnectionTest {

    /** A connection of the browser. */
    private static final class Browser {
        final List<AtmosphereResourceEventListener> listeners = new ArrayList<>();
        boolean cancelled;
        boolean closed;
        final AtmosphereResource resource = (AtmosphereResource) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{AtmosphereResource.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "addEventListener" -> {
                        listeners.add((AtmosphereResourceEventListener) args[0]);
                        yield proxy;
                    }
                    case "isCancelled" -> cancelled;
                    case "isResumed" -> false;
                    case "close" -> {
                        closed = true;
                        yield null;
                    }
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "browser";
                    default -> null;
                });
    }

    private final OwnPushConnection connection = new OwnPushConnection(new UI());
    private final Browser browser = new Browser();

    @Test
    void theEndOfARefusedConnectionIsNotItsOwn() {
        connection.connect(browser.resource);
        // what Vaadin's push handler calls for the page with the same number
        connection.connectionLost();
        assertThat(connection.isConnected()).isTrue();
    }

    @Test
    void itsOwnEndDisconnects() {
        connection.connect(browser.resource);
        browser.cancelled = true;
        connection.connectionLost();
        assertThat(connection.isConnected()).as("cancelled").isFalse();

        Browser next = new Browser();
        connection.connect(next.resource);
        next.listeners.getFirst().onThrowable(null);
        assertThat(connection.isConnected()).as("an error while it was written").isFalse();
        connection.connectionLost();
        assertThat(connection.isConnected()).isFalse();
    }

    @Test
    void theLateEndOfAnOlderConnectionLeavesTheNewOne() {
        connection.connect(browser.resource);
        Browser next = new Browser();
        connection.connect(next.resource);
        assertThat(browser.closed).as("a new connection closes the one before").isTrue();
        browser.listeners.getFirst().onDisconnect(null);
        assertThat(connection.isConnected()).isTrue();
        assertThat(next.closed).isFalse();
    }

    @Test
    void theServerCanCloseIt() {
        connection.connect(browser.resource);
        connection.disconnect();
        assertThat(connection.isConnected()).isFalse();
        assertThat(browser.closed).isTrue();
    }

    @Test
    void vaadinFindsTheFactory() {
        assertThat(ServiceLoader.load(PushConnectionFactory.class).findFirst().orElseThrow().apply(new UI())).isInstanceOf(OwnPushConnection.class);
    }
}
