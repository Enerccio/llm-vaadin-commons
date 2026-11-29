package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.extensions.InferenceScopeActions;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.shared.Registration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.function.Supplier;

/**
 * The buttons of the {@link InferenceScopeActions} for one kind of work, for the scope that is on screen: the application puts the bar
 * where it shows that work (the console of an agent run) and gives the scope when a button is clicked. Follows the actions while it
 * is shown (an extension loaded or unloaded meanwhile); empty, it takes no room.
 */
@Configurable
public class InferenceScopeActionBar extends HorizontalLayout {

    @Autowired
    private InferenceScopeActions actions;

    @Autowired
    private Localization loc;

    private final String kind;
    private final Supplier<String> scope;
    private final boolean iconsOnly;
    private Registration listening;

    /**
     * @param kind      the kind of the work ({@code InferenceSession.AGENT}...)
     * @param scope     the scope of what is on screen at the moment of a click, null while there is none (the click does nothing)
     * @param iconsOnly buttons with the icon only (the label is the accessible name), for a phone
     */
    public InferenceScopeActionBar(String kind, Supplier<String> scope, boolean iconsOnly) {
        this.kind = kind;
        this.scope = scope;
        this.iconsOnly = iconsOnly;
        setPadding(false);
        setSpacing(true);
        addAttachListener(event -> {
            sync();
            listening = actions.addListener(() -> UIUtils.accessComponent(this, this::sync));
        });
        addDetachListener(event -> {
            if (listening != null) {
                listening.remove();
                listening = null;
            }
        });
    }

    /** Shows the buttons of the actions that are registered now. */
    public void sync() {
        removeAll();
        for (InferenceScopeActions.Action action : actions.getEntries()) {
            if (!action.isFor(kind)) {
                continue;
            }
            String label = action.label().apply(loc);
            Button button = new Button(iconsOnly ? null : label, action.icon() == null ? null : action.icon().get(), event -> {
                String current = scope.get();
                if (current != null) {
                    action.run().accept(new InferenceScopeActions.InferenceScope(kind, current));
                }
            });
            button.setAriaLabel(label);
            if (iconsOnly) {
                button.setTooltipText(label);
            }
            add(button);
        }
        setVisible(getComponentCount() > 0);
    }
}
