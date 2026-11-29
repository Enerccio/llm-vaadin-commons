package com.github.enerccio.llm.commons.extensions;

import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.Component;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The place where extensions put their panels of the user's own settings, whatever the application calls it. An extension registers a
 * {@link Panel} in {@code onExtensionLoad} (owner: its symbolic name) and unregisters it in {@code onExtensionUnload} (what it forgets
 * goes with it). The application shows the panels in its settings, most simply with
 * {@link com.github.enerccio.llm.commons.ui.widgets.UserExtensionAccordion}, which follows the panels while it is open.
 * <p>
 * The application declares the bean (this class); an extension autowires it.
 */
public class UserExtensionContainer extends KeyedExtensionRegistry<UserExtensionContainer.Panel> {

    /**
     * A panel of an extension in the user's settings.
     *
     * @param key     unique, for example {@code <symbolic name>.settings}
     * @param title   the title of the panel in the language of the session
     * @param content makes the content when the settings are shown, on the request thread of the user (a new component every time:
     *                components are not shared between pages)
     */
    public record Panel(String key, Function<Localization, String> title, Supplier<Component> content) {
    }

    /** The registry of the panels, by key. */
    public UserExtensionContainer() {
        super(Panel::key);
    }
}
