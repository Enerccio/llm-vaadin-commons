package com.github.enerccio.llm.commons.ui.menu;

import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.contextmenu.ContextMenu;
import com.vaadin.flow.component.contextmenu.MenuItem;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Hr;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.server.Command;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/** A menu that is open while extensions are loaded, unloaded and replaced. */
class BuiltMenuTest {

    enum Kind { MAIN }

    static final class Item extends MenuItemDefinition<Kind, String, Integer, Item> {
        private Item(String key, Function<Localization, String> label, Consumer<String> host) {
            super(key, Kind.MAIN, label, host, null);
        }

        @Override
        protected Item self() {
            return this;
        }
    }

    /** A page whose accesses wait until the test runs them. */
    private static final class QueuedUI extends UI {
        final List<Command> accesses = new ArrayList<>();

        @Override
        public Future<Void> access(Command command) {
            accesses.add(command);
            return CompletableFuture.completedFuture(null);
        }

        void run() {
            List<Command> waiting = List.copyOf(accesses);
            accesses.clear();
            waiting.forEach(Command::execute);
        }
    }

    private final MenuRegistry<Kind, String, Integer, Item> registry = new MenuRegistry<>();
    private final List<String> calls = new ArrayList<>();
    private final ContextMenu menu = new ContextMenu();

    @BeforeEach
    void applicationItems() {
        registry.register("app", item("app.one", "one"));
        registry.register("app", item("app.two", "two"));
    }

    @AfterEach
    void cleanUp() {
        registry.unregisterAll("app");
        registry.unregisterAll("ext");
    }

    private Item item(String key, String call) {
        return new Item(key, _ -> key, _ -> calls.add(call));
    }

    private BuiltMenu<String, Integer> build() {
        return definition().build(menu, null, "host", null);
    }

    private MenuDefinition<Kind, String, Integer> definition() {
        return registry.definition(Kind.MAIN, false, null);
    }

    @Test
    void anItemOfAnExtensionThatIsReplacedIsInTheMenuAgainAndRunsTheNewOne() {
        registry.register("ext", item("ext.open", "old").position(MenuPosition.after("app.one")));
        BuiltMenu<String, Integer> built = build();

        registry.unregisterAll("ext");
        built.refresh(definition());
        assertThat(built.get("ext.open")).isNull();
        assertThat(menu.getItems()).containsExactly(built.get("app.one"), built.get("app.two"));

        Item updated = item("ext.open", "new").position(MenuPosition.after("app.one"));
        registry.register("ext", updated);
        built.refresh(definition());
        assertThat(menu.getItems()).containsExactly(built.get("app.one"), built.get("ext.open"), built.get("app.two"));
        assertThat(built.get("ext.open").isVisible()).isTrue();
        com.vaadin.flow.component.ComponentUtil.fireEvent(built.get("ext.open"), new com.vaadin.flow.component.ClickEvent<>(built.get("ext.open")));
        assertThat(calls).containsExactly("new");
    }

    @Test
    void theSameEntriesKeepTheirVaadinItems() {
        registry.register("ext", item("ext.stats", "stats").path("Tools"));
        BuiltMenu<String, Integer> built = build();
        List<MenuItem> before = menu.getItems();

        built.refresh(definition());

        assertThat(menu.getItems()).containsExactlyElementsOf(before);
        assertThat(built.getGroup("Tools").getSubMenu().getItems()).containsExactly(built.get("ext.stats"));
    }

    @Test
    void whatWasAddedToTheMenuDirectlyStaysBehindTheItems() {
        BuiltMenu<String, Integer> built = build();
        MenuItem ticked = menu.addItem(new Span("foreign"), _ -> { });
        ticked.setCheckable(true);
        ticked.setChecked(true);
        Hr line = new Hr();
        menu.addComponent(line);

        registry.register("ext", item("ext.open", "open").path("Tools"));
        built.refresh(definition());

        assertThat(menu.getChildren().toList()).containsExactly(built.get("app.one"), built.get("app.two"), built.getGroup("Tools"), ticked, line);
        assertThat(ticked.isCheckable() && ticked.isChecked()).isTrue();
    }

    @Test
    void anOpenPageIsToldOnceForSeveralChangesAndNotWhenItIsGone() {
        QueuedUI ui = new QueuedUI();
        Component component = new Div();
        List<String> refreshed = new ArrayList<>();
        registry.onChange(component, () -> refreshed.add("refresh"));
        registry.register("ext", item("ext.a", "a"));
        assertThat(ui.accesses).as("not shown yet").isEmpty();

        ui.add(component);
        assertThat(refreshed).as("what changed before it was shown").hasSize(1);

        registry.unregisterAll("ext");
        registry.register("ext", item("ext.a", "a"));
        registry.register("ext", item("ext.b", "b"));
        assertThat(ui.accesses).hasSize(1);
        ui.run();
        assertThat(refreshed).hasSize(2);

        registry.unregister("ext.b");
        ui.remove(component);
        ui.run();
        registry.unregister("ext.a");
        assertThat(ui.accesses).isEmpty();
        assertThat(refreshed).as("nothing for a component that is gone").hasSize(2);

        ui.add(component);
        assertThat(refreshed).hasSize(3);
    }
}
