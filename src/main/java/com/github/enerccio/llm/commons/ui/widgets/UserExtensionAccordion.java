package com.github.enerccio.llm.commons.ui.widgets;

import com.github.enerccio.llm.commons.extensions.UserExtensionContainer;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.accordion.Accordion;
import com.vaadin.flow.component.accordion.AccordionPanel;
import com.vaadin.flow.shared.Registration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The panels of the {@link UserExtensionContainer} as an accordion, all closed: a panel an extension registers while it is shown is
 * added, one that is unregistered (the extension was unloaded) removed. Panels added to it directly are left alone.
 */
@Configurable
public class UserExtensionAccordion extends Accordion {

    @Autowired
    private UserExtensionContainer container;

    @Autowired
    private Localization loc;

    private final Map<String, AccordionPanel> shown = new LinkedHashMap<>();
    private Registration listening;

    /** An accordion with every panel closed. */
    public UserExtensionAccordion() {
        close();
        addAttachListener(event -> {
            sync();
            listening = container.addListener(() -> UIUtils.accessComponent(this, this::sync));
        });
        addDetachListener(event -> {
            if (listening != null) {
                listening.remove();
                listening = null;
            }
        });
    }

    /** Shows the panels that are registered now. */
    public void sync() {
        Set<String> registered = new HashSet<>();
        for (UserExtensionContainer.Panel panel : container.getEntries()) {
            registered.add(panel.key());
            if (!shown.containsKey(panel.key())) {
                shown.put(panel.key(), add(panel.title().apply(loc), panel.content().get()));
            }
        }
        for (String key : Set.copyOf(shown.keySet())) {
            if (!registered.contains(key)) {
                remove(shown.remove(key));
            }
        }
    }
}
