package com.github.enerccio.llm.commons.ui.menu;

import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.shortcuts.ShortcutRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The registry of menus with an application's own kinds, host and target: the trees, groups, positions, owners and key bindings,
 * without a browser.
 */
class MenuRegistryTest {

    enum Kind { MAIN, ROW }

    static final class Item extends MenuItemDefinition<Kind, String, Integer, Item> {
        private Item(String key, Kind kind, Function<Localization, String> label, Consumer<String> host, BiConsumer<String, Integer> row) {
            super(key, kind, label, host, row);
        }

        static Item main(String key, Consumer<String> action) {
            return new Item(key, Kind.MAIN, loc -> key, action, null);
        }

        static Item row(String key, BiConsumer<String, Integer> action) {
            return new Item(key, Kind.ROW, loc -> key, null, action);
        }

        @Override
        protected Item self() {
            return this;
        }
    }

    private final MenuRegistry<Kind, String, Integer, Item> registry = new MenuRegistry<>();

    @AfterEach
    void cleanUp() {
        registry.unregisterAll("app");
        registry.unregisterAll("ext");
    }

    private static List<String> ids(List<MenuNode<String, Integer>> level) {
        return level.stream().map(MenuNode::getId).toList();
    }

    @Test
    void theMenusOfAKindHoldTheirItemsInGroupsAndPositions() {
        registry.register("app", Item.main("test.open", host -> { }));
        registry.register("app", Item.main("test.save", host -> { }));
        registry.register("app", Item.main("test.close", host -> { }).position(MenuPosition.first()));
        registry.register("ext", Item.main("ext.stats", host -> { }).path("Tools"));
        registry.register("ext", Item.main("ext.after", host -> { }).position(MenuPosition.after("test.open")));
        registry.register("app", Item.row("test.delete", (host, row) -> { }));

        MenuDefinition<Kind, String, Integer> main = registry.definition(Kind.MAIN, false, null);
        assertThat(ids(main.getRoots())).containsExactly("test.close", "test.open", "ext.after", "test.save", "Tools");
        assertThat(ids(main.getRoots().getLast().getChildren())).containsExactly("ext.stats");
        assertThat(ids(registry.definition(Kind.ROW, false, null).getRoots())).containsExactly("test.delete");
        assertThat(registry.children(Kind.MAIN, "Tools")).extracting(MenuRegistry.MenuEntry::id).containsExactly("ext.stats");
        assertThat(registry.positionOf(Kind.MAIN, "test.save")).isEqualTo(3);
    }

    @Test
    void anItemRunsWithItsHostAndTargetAndAnOwnerTakesItsItemsAway() {
        List<String> calls = new ArrayList<>();
        registry.register("app", Item.row("test.delete", (host, row) -> calls.add(host + ":" + row)));
        Item extension = Item.row("ext.mark", (host, row) -> calls.add("mark " + row)).visibleWhen((host, row) -> row != null && row > 1);
        registry.register("ext", extension);

        registry.find("test.delete").run("editor", 3);
        assertThat(extension.isVisible("editor", 1)).isFalse();
        assertThat(extension.isVisible("editor", 2)).isTrue();
        assertThat(ShortcutRegistry.get("menu.ext.mark")).as("an item with an action is an action of the key bindings").isNotNull();

        registry.unregisterAll("ext");
        extension.run("editor", 5);
        assertThat(calls).containsExactly("editor:3");
        assertThat(extension.isRetired()).isTrue();
        assertThat(ShortcutRegistry.get("menu.ext.mark")).isNull();
        assertThat(ids(registry.definition(Kind.ROW, false, null).getRoots())).containsExactly("test.delete");
    }

    @Test
    void aGroupThatIsNotForThePhoneAndItsItemsAreLeftOutThere() {
        registry.group("app", Kind.MAIN, "Layout", loc -> "Layout").phone(false);
        registry.register("app", Item.main("test.layout", host -> { }).path("Layout"));
        registry.register("app", Item.main("test.desktop", host -> { }).phone(false));
        registry.register("app", Item.main("test.both", host -> { }));

        assertThat(ids(registry.definition(Kind.MAIN, true, null).getRoots())).containsExactly("test.both");
        assertThat(ids(registry.definition(Kind.MAIN, false, null).getRoots())).containsExactly("Layout", "test.desktop", "test.both");
    }
}
