package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.domain.collections.ProtocolType;
import com.github.enerccio.llm.commons.domain.model.impl.ChatCompletionProtocol;
import com.github.enerccio.llm.commons.domain.model.impl.Protocol;
import com.github.enerccio.llm.commons.domain.service.ProtocolService;
import com.github.enerccio.llm.commons.domain.traits.*;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.github.enerccio.llm.commons.ui.widgets.DialogFocus;
import com.github.enerccio.llm.commons.ui.widgets.DialogShortcuts;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.ModalityMode;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.orderedlayout.FlexComponent;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.NumberField;
import com.vaadin.flow.component.textfield.TextField;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

/** The dialog that creates or edits a protocol. */
@Configurable
@Extendable
public class ProtocolDialog extends Dialog implements LLMInteract {

    @Autowired
    protected Localization loc;

    @Autowired
    private ProtocolService protocolService;

    private Protocol protocol;
    private Runnable onSave;

    private TextField nameField;
    private ComboBox<ProtocolType> typeCombo;
    private IntegerField maxTokensField;
    private IntegerField replyTokensField;

    private Checkbox temperatureEnabledCheckbox;
    private NumberField temperatureField;

    private Checkbox topPEnabledCheckbox;
    private NumberField topPField;

    private Checkbox frequencyPenaltyEnabledCheckbox;
    private NumberField frequencyPenaltyField;

    private Checkbox presencePenaltyEnabledCheckbox;
    private NumberField presencePenaltyField;

    private Checkbox sharedCheckbox;

    /** A dialog that creates a new protocol. */
    public ProtocolDialog() {
        this(null);
    }

    /** A dialog that edits the protocol, a new one when it is {@code null}. */
    public ProtocolDialog(Protocol protocol) {
        this.protocol = protocol;
    }

    /** Builds the dialog and opens it. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "mainLayout", type = VerticalLayout.class),
                    @APILocals(name = "formLayout", type = FormLayout.class),
                    @APILocals(name = "footerLayout", type = HorizontalLayout.class),
                    @APILocals(name = "cancelButton", type = Button.class),
                    @APILocals(name = "saveButton", type = Button.class)})
    public void create() {
        boolean isEdit = protocol != null && protocol.getId() != null;
        setHeaderTitle(isEdit ? loc.getValue(L.LABEL_EDIT_PROTOCOL) : loc.getValue(L.LABEL_NEW_PROTOCOL));
        setWidth("600px");
        setHeight("760px");
        setCloseOnEsc(false);
        setCloseOnOutsideClick(false);
        setModality(ModalityMode.STRICT);

        createFields();

        VerticalLayout mainLayout = new VerticalLayout();
        mainLayout.setSizeFull();
        mainLayout.setPadding(false);
        mainLayout.setSpacing(false);

        FormLayout formLayout = new FormLayout();
        formLayout.setWidthFull();
        formLayout.add(nameField, typeCombo);
        formLayout.add(maxTokensField, replyTokensField);
        formLayout.add(temperatureEnabledCheckbox, temperatureField);
        formLayout.add(topPEnabledCheckbox, topPField);
        formLayout.add(frequencyPenaltyEnabledCheckbox, frequencyPenaltyField);
        formLayout.add(presencePenaltyEnabledCheckbox, presencePenaltyField);
        formLayout.add(sharedCheckbox, 2);

        mainLayout.add(formLayout);
        add(mainLayout);

        if (isEdit) {
            populateFields();
        } else {
            typeCombo.setValue(ProtocolType.CHAT_COMPLETION);
            temperatureEnabledCheckbox.setValue(false);
            temperatureField.setEnabled(false);
            topPEnabledCheckbox.setValue(false);
            topPField.setEnabled(false);
            frequencyPenaltyEnabledCheckbox.setValue(false);
            frequencyPenaltyField.setEnabled(false);
            presencePenaltyEnabledCheckbox.setValue(false);
            presencePenaltyField.setEnabled(false);
        }

        HorizontalLayout footerLayout = new HorizontalLayout();
        footerLayout.setWidthFull();
        footerLayout.setJustifyContentMode(FlexComponent.JustifyContentMode.END);

        Button cancelButton = new Button(loc.getValue(L.LABEL_CANCEL), event -> close());
        Button saveButton = new Button(loc.getValue(L.LABEL_OK), event -> save());
        saveButton.setThemeName("primary");

        footerLayout.add(cancelButton, saveButton);
        getFooter().add(footerLayout);
        DialogShortcuts.submitWith(saveButton, nameField, maxTokensField, replyTokensField, temperatureField, topPField,
                frequencyPenaltyField, presencePenaltyField);
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class))
    private void createFields() {
        nameField = new TextField(loc.getValue(L.LABEL_NAME));
        nameField.setRequired(true);
        nameField.setWidthFull();
        DialogFocus.onOpen(this, nameField);

        typeCombo = new ComboBox<>(loc.getValue(L.LABEL_TYPE));
        typeCombo.setItems(ProtocolType.values());
        typeCombo.setItemLabelGenerator(type -> loc.getValue(loc.getProtocolType(type)));
        typeCombo.setRequired(true);
        typeCombo.setWidthFull();

        maxTokensField = new IntegerField(loc.getValue(L.LABEL_MAX_TOKENS));
        maxTokensField.setMin(1);
        maxTokensField.setClearButtonVisible(true);
        maxTokensField.setHelperText(loc.getValue(L.HELP_PROTOCOL_MAX_TOKENS));
        maxTokensField.setWidthFull();

        replyTokensField = new IntegerField(loc.getValue(L.LABEL_REPLY_TOKENS));
        replyTokensField.setMin(1);
        replyTokensField.setClearButtonVisible(true);
        replyTokensField.setHelperText(loc.getValue(L.HELP_PROTOCOL_REPLY_TOKENS));
        replyTokensField.setWidthFull();

        temperatureEnabledCheckbox = new Checkbox(loc.getValue(L.LABEL_ENABLE_TEMPERATURE));
        temperatureField = new NumberField(loc.getValue(L.LABEL_TEMPERATURE));
        temperatureField.setWidthFull();
        temperatureField.setEnabled(false);
        temperatureEnabledCheckbox.addValueChangeListener(event -> temperatureField.setEnabled(Boolean.TRUE.equals(event.getValue())));

        topPEnabledCheckbox = new Checkbox(loc.getValue(L.LABEL_ENABLE_TOP_P));
        topPField = new NumberField(loc.getValue(L.LABEL_TOP_P));
        topPField.setWidthFull();
        topPField.setEnabled(false);
        topPEnabledCheckbox.addValueChangeListener(event -> topPField.setEnabled(Boolean.TRUE.equals(event.getValue())));

        frequencyPenaltyEnabledCheckbox = new Checkbox(loc.getValue(L.LABEL_ENABLE_FREQUENCY_PENALTY));
        frequencyPenaltyField = new NumberField(loc.getValue(L.LABEL_FREQUENCY_PENALTY));
        frequencyPenaltyField.setWidthFull();
        frequencyPenaltyField.setEnabled(false);
        frequencyPenaltyEnabledCheckbox.addValueChangeListener(event -> frequencyPenaltyField.setEnabled(Boolean.TRUE.equals(event.getValue())));

        presencePenaltyEnabledCheckbox = new Checkbox(loc.getValue(L.LABEL_ENABLE_PRESENCE_PENALTY));
        presencePenaltyField = new NumberField(loc.getValue(L.LABEL_PRESENCE_PENALTY));
        presencePenaltyField.setWidthFull();
        presencePenaltyField.setEnabled(false);
        presencePenaltyEnabledCheckbox.addValueChangeListener(event -> presencePenaltyField.setEnabled(Boolean.TRUE.equals(event.getValue())));

        sharedCheckbox = new Checkbox(loc.getValue(L.LABEL_SHARE_WITH_OTHER_USERS));
        UIUtils.addTooltip(sharedCheckbox, loc.getValue(L.HELP_PROTOCOL_SHARED));
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class))
    private void populateFields() {
        if (protocol == null) {
            return;
        }

        nameField.setValue(StringUtils.defaultString(protocol.getName()));
        typeCombo.setValue(protocol.getProtocolType());
        // 0 / negative were stored by older versions for "not set"
        maxTokensField.setValue(limitOrNull(protocol.getMaxTokens()));
        replyTokensField.setValue(limitOrNull(protocol.getReplyTokens()));

        temperatureEnabledCheckbox.setValue(Boolean.TRUE.equals(protocol.getTemperatureEnabled()));
        temperatureField.setValue(protocol.getTemperature());
        temperatureField.setEnabled(Boolean.TRUE.equals(protocol.getTemperatureEnabled()));

        topPEnabledCheckbox.setValue(Boolean.TRUE.equals(protocol.getTopPEnabled()));
        topPField.setValue(protocol.getTopP());
        topPField.setEnabled(Boolean.TRUE.equals(protocol.getTopPEnabled()));

        frequencyPenaltyEnabledCheckbox.setValue(Boolean.TRUE.equals(protocol.getFrequencyPenaltyEnabled()));
        frequencyPenaltyField.setValue(protocol.getFrequencyPenalty());
        frequencyPenaltyField.setEnabled(Boolean.TRUE.equals(protocol.getFrequencyPenaltyEnabled()));

        presencePenaltyEnabledCheckbox.setValue(Boolean.TRUE.equals(protocol.getPresencePenaltyEnabled()));
        presencePenaltyField.setValue(protocol.getPresencePenalty());
        presencePenaltyField.setEnabled(Boolean.TRUE.equals(protocol.getPresencePenaltyEnabled()));

        sharedCheckbox.setValue(protocol.isShared());
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "name", type = String.class),
                    @APILocals(name = "type", type = ProtocolType.class),
                    @APILocals(name = "e", type = Exception.class)})
    private void save() {
        String name = nameField.getValue();
        ProtocolType type = typeCombo.getValue();

        if (StringUtils.isBlank(name) || type == null) {
            Notification.warning(loc.getValue(L.MSG_VALIDATION_FAILED_CANT_SAVE));
            return;
        }

        try {
            if (protocol == null) {
                switch (type) {
                    case CHAT_COMPLETION -> protocol = new ChatCompletionProtocol();
                    default -> throw new IllegalArgumentException("Unsupported protocol type: " + type);
                }
            }

            protocol.setName(name.trim());
            protocol.setProtocolType(type);
            // empty means "use the inference provider's limit"
            protocol.setMaxTokens(limitOrNull(maxTokensField.getValue()));
            protocol.setReplyTokens(limitOrNull(replyTokensField.getValue()));

            protocol.setTemperatureEnabled(temperatureEnabledCheckbox.getValue());
            protocol.setTemperature(temperatureField.getValue());

            protocol.setTopPEnabled(topPEnabledCheckbox.getValue());
            protocol.setTopP(topPField.getValue());

            protocol.setFrequencyPenaltyEnabled(frequencyPenaltyEnabledCheckbox.getValue());
            protocol.setFrequencyPenalty(frequencyPenaltyField.getValue());

            protocol.setPresencePenaltyEnabled(presencePenaltyEnabledCheckbox.getValue());
            protocol.setPresencePenalty(presencePenaltyField.getValue());

            protocol.setShared(Boolean.TRUE.equals(sharedCheckbox.getValue()));

            protocolService.save(protocol);
            close();

            if (onSave != null) {
                onSave.run();
            }
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    private static Integer limitOrNull(Integer value) {
        return value != null && value > 0 ? value : null;
    }

    /** What runs after the protocol was saved. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = Runnable.class))
    public Runnable getOnSave() {
        return onSave;
    }

    /** Sets what runs after the protocol was saved. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "onSave", type = Runnable.class)})
    public void setOnSave(Runnable onSave) {
        this.onSave = onSave;
    }
}