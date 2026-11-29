package com.github.enerccio.llm.commons.ui.components;

import com.github.enerccio.llm.commons.domain.traits.APIParameter;
import com.github.enerccio.llm.commons.domain.traits.APIReturn;
import com.github.enerccio.llm.commons.domain.traits.Extendable;
import com.github.enerccio.llm.commons.domain.traits.PublicAPI;
import com.github.enerccio.llm.commons.ui.JavascriptLibrary;
import com.vaadin.flow.component.ComponentEvent;
import com.vaadin.flow.component.ComponentEventListener;
import com.vaadin.flow.component.DomEvent;
import com.vaadin.flow.component.EventData;
import com.vaadin.flow.component.dependency.CssImport;
import com.vaadin.flow.component.dependency.JsModule;
import com.vaadin.flow.component.dependency.NpmPackage;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.shared.Registration;

/** A tree drawn by Treant.js from a JSON configuration, with events for clicks on its nodes. */
@NpmPackage(value = "raphael", version = "^2.3.0")
@NpmPackage(value = "treant-js", version = "^1.0.1")
@CssImport("treant-js/Treant.css")
@JsModule("./treant-connector.js")
@Extendable
public class TreantTree extends Div {

    /** Draws the tree of the Treant.js configuration. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "jsonConfig", type = String.class)})
    public void setTreeConfig(String jsonConfig) {
        JavascriptLibrary.renderTreant(getElement(), jsonConfig);
    }

    /** Adds a listener of clicks on a node. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = Registration.class),
            parameters = {@APIParameter(name = "listener", type = ComponentEventListener.class)})
    public Registration addNodeClickListener(ComponentEventListener<NodeClickEvent> listener) {
        return addListener(NodeClickEvent.class, listener);
    }

    /** Adds a listener of clicks on a link inside a node. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = Registration.class),
            parameters = {@APIParameter(name = "listener", type = ComponentEventListener.class)})
    public Registration addNodeGotoListener(ComponentEventListener<NodeGotoEvent> listener) {
        return addListener(NodeGotoEvent.class, listener);
    }

    /**
     * A link inside a node (an element with {@code data-goto-id}) was clicked; the node itself is not clicked then.
     */
    @DomEvent("node-goto")
    public static class NodeGotoEvent extends ComponentEvent<TreantTree> {

        private final String nodeId;

        /** The event of the client. */
        public NodeGotoEvent(TreantTree source,
                             boolean fromClient,
                             @EventData("event.detail.nodeId") String nodeId) {
            super(source, fromClient);
            this.nodeId = nodeId;
        }

        /** The id of the node. */
        public String getNodeId() {
            return nodeId;
        }
    }

    /** A node was clicked. */
    @DomEvent("node-click")
    public static class NodeClickEvent extends ComponentEvent<TreantTree> {

        private final String nodeId;
        private final String nodeName;
        private final String nodeTitle;

        /** The event of the client. */
        public NodeClickEvent(TreantTree source,
                              boolean fromClient,
                              @EventData("event.detail.nodeId") String nodeId,
                              @EventData("event.detail.nodeName") String nodeName,
                              @EventData("event.detail.nodeTitle") String nodeTitle) {
            super(source, fromClient);
            this.nodeId = nodeId;
            this.nodeName = nodeName;
            this.nodeTitle = nodeTitle;
        }

        /** The id of the node. */
        public String getNodeId() {
            return nodeId;
        }

        /** The name of the node. */
        public String getNodeName() {
            return nodeName;
        }

        /** The title of the node. */
        public String getNodeTitle() {
            return nodeTitle;
        }
    }

}