package com.github.enerccio.llm.commons.extensions;

import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.shared.Registration;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The registries extensions put their settings panels and scope actions into: replacing, order, removal by owner, listeners.
 */
class KeyedExtensionRegistryTest {

    private static UserExtensionContainer.Panel panel(String key) {
        return new UserExtensionContainer.Panel(key, loc -> key, () -> new Span(key));
    }

    @Test
    void aPanelWithTheSameKeyReplacesTheOldOneInItsPlace() {
        UserExtensionContainer container = new UserExtensionContainer();
        container.register("a", panel("a.settings"));
        container.register("b", panel("b.settings"));
        UserExtensionContainer.Panel newer = panel("a.settings");
        container.register("a", newer);
        assertThat(container.getEntries()).extracting(UserExtensionContainer.Panel::key).containsExactly("a.settings", "b.settings");
        assertThat(container.getEntries().getFirst()).isSameAs(newer);
    }

    @Test
    void anUnloadedExtensionTakesItsEntriesAndTheListenersAreTold() {
        UserExtensionContainer container = new UserExtensionContainer();
        AtomicInteger changes = new AtomicInteger();
        Registration listening = container.addListener(changes::incrementAndGet);
        container.register("a", panel("a.one"));
        container.register("a", panel("a.two"));
        container.register("b", panel("b.one"));
        assertThat(changes).hasValue(3);

        container.unregisterAll("a");
        assertThat(container.getEntries()).extracting(UserExtensionContainer.Panel::key).containsExactly("b.one");
        assertThat(changes).hasValue(4);
        container.unregisterAll("nobody");
        container.unregister("no.such");
        assertThat(changes).as("nothing removed, nobody told").hasValue(4);

        listening.remove();
        container.unregister("b.one");
        assertThat(changes).hasValue(4);
        assertThat(container.getEntries()).isEmpty();
    }

    @Test
    void aFailingListenerDoesNotStopTheOthers() {
        UserExtensionContainer container = new UserExtensionContainer();
        AtomicInteger told = new AtomicInteger();
        container.addListener(() -> {
            throw new IllegalStateException("gone");
        });
        container.addListener(told::incrementAndGet);
        container.register("a", panel("a.one"));
        assertThat(told).hasValue(1);
    }

    @Test
    void anActionIsForItsKindsOrForEveryKind() {
        InferenceScopeActions.Action agents = new InferenceScopeActions.Action("a.history", Set.of("agent"), loc -> "History", null,
                scope -> { });
        InferenceScopeActions.Action every = new InferenceScopeActions.Action("b.any", null, loc -> "Any", null, scope -> { });
        assertThat(agents.isFor("agent")).isTrue();
        assertThat(agents.isFor("summary")).isFalse();
        assertThat(every.isFor("summary")).isTrue();
    }
}
