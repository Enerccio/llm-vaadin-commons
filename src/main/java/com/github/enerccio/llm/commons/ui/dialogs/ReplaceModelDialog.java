package com.github.enerccio.llm.commons.ui.dialogs;

import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.domain.model.impl.AI;
import com.github.enerccio.llm.commons.domain.service.AIService;
import com.github.enerccio.llm.commons.domain.service.LockedException;
import com.github.enerccio.llm.commons.domain.service.ModelReplacementService;
import com.github.enerccio.llm.commons.domain.service.ModelScope;
import com.github.enerccio.llm.commons.domain.traits.*;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.LLMInteract;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.ModalityMode;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.*;

/**
 * Replaces a model by another one in what the user stored: the model to replace, the one that takes its place and a checkbox for each area
 * of the application ({@link ModelScope}). A model somebody uses now can't be replaced, the dialog says who does.
 */
@Configurable
@Extendable
public class ReplaceModelDialog extends Dialog implements LLMInteract {

    @Autowired
    private Localization loc;

    @Autowired
    private AIService aiService;

    @Autowired
    private ModelReplacementService replacementService;

    private final Runnable onChange;
    private final List<AI> models = new ArrayList<>();
    private final Map<String, Checkbox> scopeBoxes = new LinkedHashMap<>();
    private ComboBox<AI> fromCombo;
    private ComboBox<AI> toCombo;
    private Span inUse;
    private Button replaceButton;

    /** @param onChange told after a model was replaced, may be null */
    public ReplaceModelDialog(Runnable onChange) {
        this.onChange = onChange;
    }

    /** Builds the content; call it before {@link #open()}. */
    @PublicAPI(from = "1.1.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "hint", type = Span.class),
                    @APILocals(name = "content", type = VerticalLayout.class),
                    @APILocals(name = "scope", type = ModelScope.class),
                    @APILocals(name = "box", type = Checkbox.class),
                    @APILocals(name = "cancel", type = Button.class),
                    @APILocals(name = "e", type = Exception.class)})
    public void create() {
        setHeaderTitle(loc.getValue(L.LABEL_REPLACE_MODEL));
        setWidth("560px");
        setMaxWidth("96%");
        setModality(ModalityMode.STRICT);
        setCloseOnOutsideClick(false);
        UIUtils.fitPhone(this, false);

        Span hint = new Span(loc.getValue(L.HELP_REPLACE_MODEL));
        hint.addClassName(CssStyles.HINT_TEXT);

        fromCombo = new ComboBox<>(loc.getValue(L.LABEL_MODEL_TO_REPLACE));
        fromCombo.setItemLabelGenerator(AI::getName);
        fromCombo.setWidthFull();
        toCombo = new ComboBox<>(loc.getValue(L.LABEL_REPLACE_IT_WITH));
        toCombo.setItemLabelGenerator(AI::getName);
        toCombo.setWidthFull();
        inUse = new Span();
        inUse.addClassName(CssStyles.TEXT_ERROR);
        inUse.setVisible(false);

        VerticalLayout content = new VerticalLayout(hint, fromCombo, inUse, toCombo);
        content.setPadding(false);
        for (ModelScope scope : replacementService.getScopes()) {
            Checkbox box = new Checkbox(scope.getLabel(loc), true);
            box.setHelperText(scope.getHelp(loc));
            box.addValueChangeListener(_ -> update());
            scopeBoxes.put(scope.getId(), box);
            content.add(box);
        }
        add(content);

        replaceButton = new Button(loc.getValue(L.LABEL_REPLACE), _ -> replace());
        replaceButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        Button cancel = new Button(loc.getValue(L.LABEL_CANCEL), _ -> close());
        getFooter().add(cancel, replaceButton);

        try {
            models.addAll(aiService.findAllForUser());
            models.sort(Comparator.comparing(AI::getName, String.CASE_INSENSITIVE_ORDER));
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
        fromCombo.setItems(models);
        toCombo.setItems(models);
        fromCombo.addValueChangeListener(_ -> onFromChanged());
        toCombo.addValueChangeListener(_ -> update());
        update();
    }

    @PublicAPI(from = "1.1.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "from", type = AI.class),
                    @APILocals(name = "chosen", type = AI.class)})
    private void onFromChanged() {
        AI from = fromCombo.getValue();
        AI chosen = toCombo.getValue();
        toCombo.setItems(models.stream().filter(ai -> from == null || !ai.getId().equals(from.getId())).toList());
        toCombo.setValue(chosen != null && from != null && chosen.getId().equals(from.getId()) ? null : chosen);
        checkUses();
        update();
    }

    /** Says who uses the model that is chosen to be replaced. */
    @PublicAPI(from = "1.1.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "uses", type = List.class),
                    @APILocals(name = "e", type = Exception.class)})
    private void checkUses() {
        try {
            List<String> uses = replacementService.findUses(fromCombo.getValue());
            inUse.setText(uses.isEmpty() ? "" : String.format(loc.getValue(L.ERROR_MODEL_IN_USE), String.join(", ", uses)));
            inUse.setVisible(!uses.isEmpty());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    @PublicAPI(from = "1.1.0",
            returns = @APIReturn(type = void.class))
    private void update() {
        replaceButton.setEnabled(fromCombo.getValue() != null && toCombo.getValue() != null && !inUse.isVisible()
                && scopeBoxes.values().stream().anyMatch(Checkbox::getValue));
    }

    @PublicAPI(from = "1.1.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "chosen", type = List.class),
                    @APILocals(name = "e", type = LockedException.class),
                    @APILocals(name = "e", type = Exception.class)})
    private void replace() {
        List<String> chosen = scopeBoxes.entrySet().stream().filter(entry -> entry.getValue().getValue()).map(Map.Entry::getKey).toList();
        try {
            int count = replacementService.replace(fromCombo.getValue(), toCombo.getValue(), chosen);
            if (count == 0) {
                // the dialog stays: another area or model may be meant
                Notification.warning(loc.getValue(L.MSG_MODEL_NOT_USED));
                return;
            }
            Notification.success(String.format(loc.getValue(L.MSG_MODEL_REPLACED), count));
            close();
            if (onChange != null) {
                onChange.run();
            }
        } catch (LockedException e) {
            Notification.warning(e.describe(loc));
            checkUses();
            update();
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }
}
