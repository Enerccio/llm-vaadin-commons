package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.model.impl.Protocol;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.domain.service.ProtocolService;
import com.github.enerccio.llm.commons.domain.traits.APIParameter;
import com.github.enerccio.llm.commons.domain.traits.APIReturn;
import com.github.enerccio.llm.commons.domain.traits.Extendable;
import com.github.enerccio.llm.commons.domain.traits.PublicAPI;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.List;

/**
 * A model and a protocol to choose from the ones the user can use, for a dialog that runs the model with a choice of
 * its own (it starts with the model the owner of the dialog wants, the user can change it for this run). The protocol
 * is optional.
 */
@Configurable(preConstruction = true)
@Extendable
public class ModelProtocolPicker extends HorizontalLayout {

    @Autowired
    private Localization loc;

    @Autowired
    private AIService aiService;

    @Autowired
    private ProtocolService protocolService;

    private final ComboBox<AI> aiCombo;
    private final ComboBox<Protocol> protocolCombo;

    /** A picker of a model and a protocol. */
    public ModelProtocolPicker() {
        aiCombo = new ComboBox<>(loc.getValue(L.LABEL_MODEL));
        aiCombo.setItemLabelGenerator(AI::getName);
        aiCombo.setClearButtonVisible(true);
        aiCombo.setWidth("260px");

        protocolCombo = new ComboBox<>(loc.getValue(L.LABEL_PROTOCOLS));
        protocolCombo.setItemLabelGenerator(Protocol::getName);
        protocolCombo.setClearButtonVisible(true);
        protocolCombo.setWidth("260px");

        try {
            List<AI> models = aiService.findAllForUser();
            aiCombo.setItems(models);
            List<Protocol> protocols = protocolService.findAllForUser();
            protocolCombo.setItems(protocols);
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }

        setAlignItems(FlexComponent.Alignment.BASELINE);
        setPadding(false);
        if (UIUtils.isPhone()) {
            // two boxes of 260 pixels do not fit next to each other: the protocol goes under the model
            setWrap(true);
            setSpacing(false);
            setWidthFull();
            aiCombo.setWidthFull();
            protocolCombo.setWidthFull();
        }
        add(aiCombo, protocolCombo);
    }

    /**
     * Selects the model and the protocol; null clears the choice.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "ai", type = AI.class),
                    @APIParameter(name = "protocol", type = Protocol.class)})
    public void setSelection(AI ai, Protocol protocol) {
        aiCombo.setValue(ai);
        protocolCombo.setValue(protocol);
    }

    /**
     * Sets the text both boxes show while nothing is chosen.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "placeholder", type = String.class)})
    public void setPlaceholder(String placeholder) {
        aiCombo.setPlaceholder(placeholder);
        protocolCombo.setPlaceholder(placeholder);
    }

    /**
     * The chosen model, null when there is none.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = AI.class))
    public AI getAi() {
        return aiCombo.getValue();
    }

    /**
     * The chosen protocol, null for none.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = Protocol.class))
    public Protocol getProtocol() {
        return protocolCombo.getValue();
    }

    /**
     * Calls {@code listener} when the model or the protocol is changed, by the user or by {@link #setSelection}.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "listener", type = Runnable.class)})
    public void addSelectionListener(Runnable listener) {
        aiCombo.addValueChangeListener(_ -> listener.run());
        protocolCombo.addValueChangeListener(_ -> listener.run());
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "enabled", type = boolean.class)})
    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        aiCombo.setEnabled(enabled);
        protocolCombo.setEnabled(enabled);
    }
}
