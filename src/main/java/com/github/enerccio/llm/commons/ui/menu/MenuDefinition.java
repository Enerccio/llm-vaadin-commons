package com.github.enerccio.llm.commons.ui.menu;

import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.shortcuts.KeyBindings;
import com.vaadin.flow.component.contextmenu.HasMenuItems;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * One of the menus of an editor as the {@link MenuRegistry} defines it for the moment it is asked: the tree of its items and groups
 * in the order they are shown, and the keys of the user, the changed ones or the defaults. The editor builds its menu from it
 * ({@link #build}) and gives it again to {@link BuiltMenu#refresh} when the keys changed.
 *
 * @param <K> the enum of the menus
 * @param <H> the host of the menu
 * @param <T> the target of the menu
 */
public final class MenuDefinition<K extends Enum<K>, H, T> {

    private final K kind;
    private final List<MenuNode<H, T>> roots;
    private final List<MenuItemDefinition<?, H, T, ?>> items;
    private final KeyBindings bindings;

    MenuDefinition(K kind, List<MenuNode<H, T>> roots, KeyBindings bindings) {
        this.kind = kind;
        this.roots = List.copyOf(roots);
        List<MenuItemDefinition<?, H, T, ?>> all = new ArrayList<>();
        collect(roots, all);
        this.items = List.copyOf(all);
        this.bindings = bindings;
    }

    private static <H, T> void collect(List<MenuNode<H, T>> nodes, List<MenuItemDefinition<?, H, T, ?>> into) {
        for (MenuNode<H, T> node : nodes) {
            if (node.getItem() != null) {
                into.add(node.getItem());
            }
            collect(node.getChildren(), into);
        }
    }

    /**
     * The entries of the top level of the menu in the order they are shown; the groups and the items that hold a sub menu have their
     * entries in {@link MenuNode#getChildren}.
     */
    public List<MenuNode<H, T>> getRoots() {
        return roots;
    }

    /** The kind of the menu. */
    public K getKind() {
        return kind;
    }

    /**
     * The items of the menu, the ones of sub menus too, in the order they are shown (the order of the tree, depth first).
     */
    public List<MenuItemDefinition<?, H, T, ?>> getItems() {
        return items;
    }

    /**
     * The key combination of the action, null for none or when the menu shows no keys (the phone).
     */
    public String keyOf(String actionId) {
        return bindings == null || actionId == null ? null : bindings.get(actionId);
    }

    /**
     * Adds the items to the menu (a {@code ContextMenu} or the sub menu of a menu bar item) and wires them: a click runs the item for
     * the host and the target of the moment.
     *
     * @param target the target the menu is of, null for a menu of the host
     */
    public BuiltMenu<H, T> build(HasMenuItems menu, Localization loc, H host, Supplier<T> target) {
        return new BuiltMenu<>(this, menu, loc, host, target);
    }
}
