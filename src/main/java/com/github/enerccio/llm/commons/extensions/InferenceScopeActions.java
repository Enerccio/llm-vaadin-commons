package com.github.enerccio.llm.commons.extensions;

import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.icon.AbstractIcon;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Actions extensions offer for the work of one inference scope ({@link com.github.enerccio.llm.commons.domain.service.InferenceSession}:
 * a kind and a scope, for example the run of an agent), shown by the application where it shows that work. The prompt history of an
 * agent's run is one: its button opens the requests of that scope. The application shows the actions with
 * {@link com.github.enerccio.llm.commons.ui.widgets.InferenceScopeActionBar} and gives the scope of what is on screen when one is
 * clicked.
 * <p>
 * The application declares the bean (this class); an extension autowires it and registers its actions in {@code onExtensionLoad}.
 */
public class InferenceScopeActions extends KeyedExtensionRegistry<InferenceScopeActions.Action> {

    /**
     * An action for a scope.
     *
     * @param key   unique, for example {@code <symbolic name>.history}
     * @param kinds the kinds of scope it is for ({@code InferenceSession.AGENT}...), empty for every kind
     * @param label the text of its button in the language of the session (also the accessible name when only the icon is shown)
     * @param icon  the icon of its button, null for none
     * @param run   what it does, with the scope that is on screen, on the request thread of the user
     */
    public record Action(String key, java.util.Set<String> kinds, Function<Localization, String> label,
                         Supplier<? extends AbstractIcon<?>> icon, Consumer<InferenceScope> run) {

        /** An action; {@code null} kinds are every kind. */
        public Action {
            kinds = kinds == null ? java.util.Set.of() : java.util.Set.copyOf(kinds);
        }

        /** Whether the action is for the kind of scope. */
        public boolean isFor(String kind) {
            return kinds.isEmpty() || kinds.contains(kind);
        }
    }

    /**
     * The scope an action is run for: the kind of the work and its scope, as the requests of that work open their
     * {@code InferenceSession} ({@code InferenceSession.Scope}).
     */
    public record InferenceScope(String kind, String scope) {
    }

    /** The registry of the actions, by key. */
    public InferenceScopeActions() {
        super(Action::key);
    }
}
