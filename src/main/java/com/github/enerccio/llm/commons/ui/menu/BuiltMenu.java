package com.github.enerccio.llm.commons.ui.menu;

import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.contextmenu.ContextMenuBase;
import com.vaadin.flow.component.contextmenu.HasMenuItems;
import com.vaadin.flow.component.contextmenu.MenuItem;
import com.vaadin.flow.component.contextmenu.SubMenuBase;
import com.vaadin.flow.component.html.Hr;

import java.util.*;
import java.util.function.Supplier;

/**
 * A menu of an editor made from a {@link MenuDefinition}: the Vaadin items by the key of their definition (to reach the item of a
 * key) and by the path of their group, refreshed by {@link #refresh} with the text, the visibility, the state and the key hint each
 * item has for the host and the target of the moment. A group is shown while one of its entries is, and the line after an entry only
 * while the entry is and another entry follows it.
 *
 * @param <H> the host of the menu
 * @param <T> the target of the menu
 */
public final class BuiltMenu<H, T> {

    private final Localization loc;
    private final H host;
    private final Supplier<T> target;
    private final Map<MenuNode<H, T>, MenuItem> menuItems = new IdentityHashMap<>();
    private final Map<MenuNode<H, T>, MenuItemContent> contents = new IdentityHashMap<>();
    private final Map<MenuNode<H, T>, Hr> separators = new IdentityHashMap<>();
    private final Map<String, MenuItem> items = new LinkedHashMap<>();
    private final Map<String, MenuItem> groups = new HashMap<>();
    private final Map<String, List<String>> shownChoices = new LinkedHashMap<>();
    private final HasMenuItems menu;
    // the entries the Vaadin items were made for; a definition that is asked later is a new tree, often of the same entries
    private List<MenuNode<H, T>> roots = List.of();
    private MenuDefinition<?, H, T> definition;

    BuiltMenu(MenuDefinition<?, H, T> definition, HasMenuItems menu, Localization loc, H host, Supplier<T> target) {
        this.definition = definition;
        this.loc = loc;
        this.host = host;
        this.target = target;
        this.menu = menu;
        refresh(definition);
    }

    // makes the Vaadin items of the entries again; what others added to the menu stays, after them
    private void rebuild(List<MenuNode<H, T>> entries) {
        List<Component> own = new ArrayList<>();
        for (MenuNode<H, T> node : roots) {
            own.add(menuItems.get(node));
            if (separators.containsKey(node)) {
                own.add(separators.get(node));
            }
        }
        List<Component> others = children(menu).stream().filter(child -> own.stream().noneMatch(mine -> mine == child)).toList();
        // not one by one: an item that is no child any more (an extension took it out) would be refused
        if (!own.isEmpty() || !others.isEmpty()) {
            removeAll(menu);
        }
        menuItems.clear();
        contents.clear();
        separators.clear();
        items.clear();
        groups.clear();
        shownChoices.clear();
        roots = entries;
        for (MenuNode<H, T> node : roots) {
            add(menu, node);
        }
        others.forEach(other -> addAgain(menu, other));
    }

    private static boolean sameEntries(List<? extends MenuNode<?, ?>> one, List<? extends MenuNode<?, ?>> other) {
        if (one.size() != other.size()) {
            return false;
        }
        for (int i = 0; i < one.size(); i++) {
            MenuNode<?, ?> a = one.get(i);
            MenuNode<?, ?> b = other.get(i);
            if (!a.getId().equals(b.getId()) || a.getItem() != b.getItem() || a.group() != b.group() || !sameEntries(a.getChildren(), b.getChildren())) {
                return false;
            }
        }
        return true;
    }

    private static List<Component> children(HasMenuItems menu) {
        return switch (menu) {
            case ContextMenuBase<?, ?, ?> contextMenu -> contextMenu.getChildren().toList();
            case SubMenuBase<?, ?, ?> subMenu -> subMenu.getChildren().toList();
            default -> List.of();
        };
    }

    private static void removeAll(HasMenuItems menu) {
        if (menu instanceof ContextMenuBase<?, ?, ?> contextMenu) {
            contextMenu.removeAll();
        } else if (menu instanceof SubMenuBase<?, ?, ?> subMenu) {
            subMenu.removeAll();
        }
    }

    // Vaadin adds no item that can be ticked as a component
    private static void addAgain(HasMenuItems menu, Component component) {
        if (component instanceof MenuItem item && item.isCheckable()) {
            boolean checked = item.isChecked();
            item.setCheckable(false);
            addComponent(menu, item);
            item.setCheckable(true);
            item.setChecked(checked);
        } else {
            addComponent(menu, component);
        }
    }

    private void add(HasMenuItems menu, MenuNode<H, T> node) {
        MenuItemContent content = new MenuItemContent(node.createIcon());
        MenuItemDefinition<?, H, T, ?> item = node.getItem();
        MenuItem menuItem = menu.addItem(content, event -> {
            if (item != null) {
                run(item);
            }
        });
        if (item != null) {
            if (item.isCheckable()) {
                menuItem.setCheckable(true);
            }
            items.put(item.getKey(), menuItem);
        } else {
            groups.put(node.getId(), menuItem);
        }
        menuItems.put(node, menuItem);
        contents.put(node, content);
        for (MenuNode<H, T> child : node.getChildren()) {
            add(menuItem.getSubMenu(), child);
        }
        if (node.hasSeparatorAfter()) {
            Hr separator = new Hr();
            addComponent(menu, separator);
            separators.put(node, separator);
        }
    }

    // what ContextMenu.addSeparator does, with the line kept to show and hide it
    private static void addComponent(HasMenuItems menu, Component component) {
        if (menu instanceof ContextMenuBase<?, ?, ?> contextMenu) {
            contextMenu.addComponent(component);
        } else if (menu instanceof SubMenuBase<?, ?, ?> subMenu) {
            subMenu.addComponent(component);
        }
    }

    private void run(MenuItemDefinition<?, H, T, ?> item) {
        if (!item.hasAction()) {
            return;
        }
        item.run(host, target == null ? null : target.get());
        // what an item changed (a ticked item, a target that is no longer the last) shows the next time the menu opens, a menu bar
        // menu is not reopened by a lazy listener
        refresh(definition);
    }

    /**
     * The item of the key, null when the menu has none.
     */
    public MenuItem get(String key) {
        return items.get(key);
    }

    /**
     * The item of the group with this path, null when the menu has none.
     */
    public MenuItem getGroup(String path) {
        return groups.get(path);
    }

    /**
     * Works out the text, the visibility, the enabled and ticked state and the key of every item again, for the keys of the definition
     * (a new one after the user changed them). When the definition has other entries than the menu (an extension was loaded, unloaded or
     * replaced), the items are made again, so an item of {@link #get} is not to be kept; what was added to the menu directly stays
     * behind them.
     */
    public void refresh(MenuDefinition<?, H, T> definition) {
        this.definition = definition;
        if (!sameEntries(roots, definition.getRoots())) {
            rebuild(definition.getRoots());
        }
        refreshLevel(roots, target == null ? null : target.get());
    }

    // returns whether an entry of the level is shown
    private boolean refreshLevel(List<MenuNode<H, T>> level, T current) {
        boolean[] shown = new boolean[level.size()];
        boolean any = false;
        for (int i = 0; i < shown.length; i++) {
            shown[i] = refreshNode(level.get(i), current);
            any |= shown[i];
        }
        boolean later = false;
        for (int i = shown.length - 1; i >= 0; i--) {
            Hr separator = separators.get(level.get(i));
            if (separator != null) {
                separator.setVisible(shown[i] && later);
            }
            later |= shown[i];
        }
        return any;
    }

    private boolean refreshNode(MenuNode<H, T> node, T current) {
        MenuItem menuItem = menuItems.get(node);
        MenuItemContent content = contents.get(node);
        boolean entries = refreshLevel(node.getChildren(), current);
        if (node.isGroup()) {
            content.set(node.getText(loc, host, current), null);
            menuItem.setVisible(entries);
            return entries;
        }
        MenuItemDefinition<?, H, T, ?> item = node.getItem();
        content.set(item.getText(loc, host, current), definition.keyOf(item.getHintAction(host, current)));
        boolean visible = item.isVisible(host, current);
        // an item that only holds a sub menu is no use without an entry in it
        if (visible && !item.hasAction() && !item.hasChoices() && !node.getChildren().isEmpty()) {
            visible = entries;
        }
        menuItem.setVisible(visible);
        menuItem.setEnabled(item.isEnabled(host, current));
        if (item.isCheckable()) {
            menuItem.setChecked(item.isChecked(host));
        }
        if (item.hasChoices()) {
            refreshChoices(item, menuItem);
        }
        return visible;
    }

    // the sub menu is made again only when what it shows changed
    private void refreshChoices(MenuItemDefinition<?, H, T, ?> item, MenuItem menuItem) {
        List<MenuItemDefinition.Choice> choices = item.getChoices(host);
        // the actions are new lambdas every time: what the user sees is the text and the tick
        List<String> shown = choices.stream().map(choice -> choice.text() + "\u0000" + choice.checked()).toList();
        if (shown.equals(shownChoices.get(item.getKey()))) {
            return;
        }
        shownChoices.put(item.getKey(), shown);
        menuItem.getSubMenu().removeAll();
        for (MenuItemDefinition.Choice choice : choices) {
            MenuItem entry = menuItem.getSubMenu().addItem(choice.text(), event -> {
                if (!item.isRetired()) {
                    choice.action().run();
                    refresh(definition);
                }
            });
            entry.setCheckable(true);
            entry.setChecked(choice.checked());
        }
    }

    /**
     * Refreshes with the definition the menu has; the entries stay the same, see {@link #refresh(MenuDefinition)}.
     */
    public void refresh() {
        refresh(definition);
    }
}
