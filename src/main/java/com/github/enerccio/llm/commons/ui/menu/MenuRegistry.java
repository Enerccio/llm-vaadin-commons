package com.github.enerccio.llm.commons.ui.menu;

import com.github.enerccio.llm.commons.extensions.ExtensionRegistrations;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.loc.LocalizationKey;
import com.github.enerccio.llm.commons.ui.shortcuts.KeyBindings;
import com.github.enerccio.llm.commons.ui.shortcuts.ShortcutAction;
import com.github.enerccio.llm.commons.ui.shortcuts.ShortcutRegistry;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.UIDetachedException;
import com.vaadin.flow.shared.Registration;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The items of the menus of an editor, by the kind of menu ({@code K}, an enum of the application: the menu of the editor, the menu
 * of one of its items, ...). The application registers its own (a subclass that is a Spring bean registers them when it starts), an
 * extension registers its items when it is loaded and unregisters them in {@code onExtensionUnload} (a bundle that is unloaded loses
 * the rest by its name). The editor asks for a {@link MenuDefinition} of a kind and builds its menu from it; a menu that is refreshed with
 * a new definition gets the items that are registered then, see {@link #onChange}. Items and groups are named by plain string keys: the application keeps its keys where its
 * extensions find them.
 * <p>
 * Every item that has an action is also an action of the key bindings of the user (see {@link ShortcutRegistry}): it is listed in the
 * settings with the key it was registered with, none for a new item, and the menus show the key the user has.
 * <p>
 * The shape of a menu is made of the {@link MenuItemDefinition#path paths} of the items: the groups on the path are sub menus (made
 * when a menu is built, shared by everyone who names them, {@link #group} gives one a translated text and an icon), and the
 * {@link MenuItemDefinition#position positions} order the entries of a level. {@link #children} and {@link #positionOf} tell where
 * things are now, for an extension that wants its item somewhere.
 *
 * @param <K> the enum of the menus
 * @param <H> the host: the editor the menus belong to
 * @param <T> the target: what the menu of an item of the editor is for
 * @param <I> the items, the application's subclass of {@link MenuItemDefinition}
 */
public class MenuRegistry<K extends Enum<K>, H, T, I extends MenuItemDefinition<K, H, T, I>> implements ExtensionRegistrations {

    private static final String PATH_SEPARATOR = " › ";

    private final Map<String, I> items = new LinkedHashMap<>();
    private final Map<String, String> owners = new HashMap<>();
    private final Map<String, Long> itemOrder = new HashMap<>();
    private final Map<String, MenuGroup<K>> groups = new HashMap<>();
    private final Map<String, String> groupOwners = new HashMap<>();
    private final Map<String, Long> groupOrder = new HashMap<>();
    private long sequence;
    // the open pages, told when the entries change
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile long changes;

    /**
     * Adds the item (one with the same key is replaced); a sub menu item comes after its parent. An item that has an action becomes an
     * action of the key bindings if its action id is not one yet.
     *
     * @param owner who registers it, the symbolic name of the bundle of an extension; see {@link #unregisterAll}
     */
    public void register(String owner, I item) {
        add(owner, item);
        changed();
    }

    private synchronized void add(String owner, I item) {
        I replaced = items.put(item.getKey(), item);
        if (replaced != null && replaced != item) {
            replaced.retire();
        }
        owners.put(item.getKey(), owner);
        // a new item goes after the ones registered before, one that is replaced keeps its place
        itemOrder.computeIfAbsent(item.getKey(), key -> sequence++);
        String actionId = item.getActionId();
        if (item.hasAction() && actionId != null && ShortcutRegistry.get(actionId) == null) {
            ShortcutRegistry.register(new ShortcutAction(actionId, loc -> qualifiedLabel(item, loc), item.getDefaultKey(), null));
        }
    }

    /**
     * Registers the text, the icon and the place of a group, the sub menu that the paths of the items make (one with the same path is
     * replaced). It needs no registration: a group without one shows the last name of its path and goes where its first item does.
     * Everyone who gives the same path shares the group.
     *
     * @param owner who registers it, see {@link #unregisterAll}
     * @param path  the names of the group and of the groups it is in, outermost first, separated by {@code /}
     */
    public MenuGroup<K> group(String owner, K kind, String path, Function<Localization, String> label) {
        MenuGroup<K> group = addGroup(owner, kind, path, label);
        changed();
        return group;
    }

    private synchronized MenuGroup<K> addGroup(String owner, K kind, String path, Function<Localization, String> label) {
        String normalized = MenuPath.join(MenuPath.parse(path));
        MenuGroup<K> group = new MenuGroup<>(kind, normalized, label);
        String id = groupId(kind, normalized);
        groups.put(id, group);
        groupOwners.put(id, owner);
        groupOrder.computeIfAbsent(id, key -> sequence++);
        return group;
    }

    /** A group with a localized text; see {@link #group(String, Enum, String, Function)}. */
    public MenuGroup<K> group(String owner, K kind, String path, LocalizationKey label) {
        return group(owner, kind, path, loc -> loc.getValue(label));
    }

    private static String groupId(Enum<?> kind, String path) {
        return kind.name() + ":" + path;
    }

    // "Analysis > Statistics": the name of the action in the key bindings of the user, with the groups it is in
    private synchronized String qualifiedLabel(I item, Localization loc) {
        List<String> names = item.getParent() == null ? item.getPath() : List.of();
        StringBuilder label = new StringBuilder();
        for (int i = 0; i < names.size(); i++) {
            MenuGroup<K> group = groups.get(groupId(item.getKind(), MenuPath.join(names, i + 1)));
            String text = group == null ? null : group.getText(loc);
            label.append(text == null ? names.get(i) : text).append(PATH_SEPARATOR);
        }
        return label.append(item.getLabel(loc)).toString();
    }

    /** Removes the item of the key. */
    public void unregister(String key) {
        remove(key);
        changed();
    }

    private synchronized void remove(String key) {
        I removed = items.remove(key);
        owners.remove(key);
        itemOrder.remove(key);
        if (removed != null) {
            // the menus built with it hide it and it runs nothing
            removed.retire();
        }
        if (removed != null && removed.getActionId() != null
                && items.values().stream().noneMatch(other -> removed.getActionId().equals(other.getActionId()))) {
            ShortcutRegistry.unregister(removed.getActionId());
        }
    }

    /**
     * Removes the items and the groups an owner registered.
     */
    @Override
    public void unregisterAll(String owner) {
        removeAll(owner);
        changed();
    }

    private synchronized void removeAll(String owner) {
        new ArrayList<>(owners.entrySet()).stream().filter(entry -> Objects.equals(owner, entry.getValue()))
                .map(Map.Entry::getKey).forEach(this::remove);
        new ArrayList<>(groupOwners.entrySet()).stream().filter(entry -> Objects.equals(owner, entry.getValue()))
                .map(Map.Entry::getKey).forEach(id -> {
                    groups.remove(id);
                    groupOwners.remove(id);
                    groupOrder.remove(id);
                });
    }

    // outside of the lock of the registry: a listener can run the change of a page at once, which asks the registry
    private void changed() {
        synchronized (this) {
            changes++;
        }
        listeners.forEach(Runnable::run);
    }

    /**
     * Keeps a menu that is always there (the sub menu of a menu bar item) up to date: runs the refresh in the page of the component when
     * items or groups are registered or unregistered while the component is attached, once for several changes, and when it is attached
     * again after a change. The refresh gives the menu the definition of now, {@code menu.refresh(registry.definition(...))}. A menu
     * that is refreshed with a new definition each time it opens needs none of it.
     */
    public void onChange(Component component, Runnable refresh) {
        long[] seen = {changes};
        AtomicReference<Registration> listening = new AtomicReference<>();
        Consumer<UI> listen = ui -> {
            AtomicBoolean waiting = new AtomicBoolean();
            Runnable listener = () -> {
                if (!waiting.compareAndSet(false, true)) {
                    return;
                }
                try {
                    ui.access(() -> {
                        waiting.set(false);
                        seen[0] = changes;
                        if (component.isAttached()) {
                            refresh.run();
                        }
                    });
                } catch (UIDetachedException e) {
                    // the page is closed
                    waiting.set(false);
                }
            };
            listeners.add(listener);
            Registration previous = listening.getAndSet(() -> listeners.remove(listener));
            if (previous != null) {
                previous.remove();
            }
            if (seen[0] != changes) {
                seen[0] = changes;
                refresh.run();
            }
        };
        component.addAttachListener(event -> listen.accept(event.getUI()));
        component.addDetachListener(_ -> {
            Registration registration = listening.getAndSet(null);
            if (registration != null) {
                registration.remove();
            }
        });
        component.getUI().ifPresent(listen);
    }

    /** The item of the key, {@code null} when there is none. */
    public synchronized I find(String key) {
        return items.get(key);
    }

    /**
     * The first item whose action has this id, null when none or when an action of the application has no item.
     */
    public synchronized I findByAction(String actionId) {
        return items.values().stream().filter(item -> item.hasAction() && Objects.equals(actionId, item.getActionId()))
                .findFirst().orElse(null);
    }

    /**
     * The menu of the kind as it is now.
     *
     * @param phone    whether it is for the phone, which leaves out the items and groups that are desktop only
     * @param bindings the keys of the user, shown with the items; null when the menu shows no keys (the phone has no keyboard)
     */
    public synchronized MenuDefinition<K, H, T> definition(K kind, boolean phone, KeyBindings bindings) {
        return new MenuDefinition<>(kind, tree(kind, phone), bindings);
    }

    /**
     * The entries of a level of the menu of the kind in the order they are shown, whatever their state: the items and the groups
     * directly in the group with this path (blank for the top level), each with its id (the key of the item or the path of the group)
     * and its index. For an extension that looks for a place for its own item, see {@link MenuPosition}.
     *
     * @param path the path of the group, empty for the top level; an item that holds a sub menu is named by its key
     */
    public synchronized List<MenuEntry> children(K kind, String path) {
        List<MenuNode<H, T>> level = tree(kind, false);
        String wanted = MenuPath.join(MenuPath.parse(path));
        if (!wanted.isEmpty()) {
            MenuNode<H, T> holder = find(level, wanted);
            if (holder == null) {
                return List.of();
            }
            level = holder.getChildren();
        }
        List<MenuEntry> entries = new ArrayList<>();
        for (int i = 0; i < level.size(); i++) {
            entries.add(new MenuEntry(level.get(i).getId(), level.get(i).isGroup(), i));
        }
        return entries;
    }

    /**
     * The index of the item or the group among the entries of its level, -1 when the menu has none.
     *
     * @param id the key of the item or the path of the group
     */
    public synchronized int positionOf(K kind, String id) {
        List<MenuNode<H, T>> level = levelOf(tree(kind, false), id);
        if (level == null) {
            return -1;
        }
        for (int i = 0; i < level.size(); i++) {
            if (level.get(i).getId().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    /**
     * An entry of a level of a menu.
     *
     * @param id    the key of the item or the path of the group
     * @param group whether it is a group
     * @param index its place among the entries of the level
     */
    public record MenuEntry(String id, boolean group, int index) {
    }

    private static <H, T> MenuNode<H, T> find(List<MenuNode<H, T>> nodes, String id) {
        for (MenuNode<H, T> node : nodes) {
            if (node.getId().equals(id)) {
                return node;
            }
            MenuNode<H, T> inside = find(node.getChildren(), id);
            if (inside != null) {
                return inside;
            }
        }
        return null;
    }

    private static <H, T> List<MenuNode<H, T>> levelOf(List<MenuNode<H, T>> nodes, String id) {
        for (MenuNode<H, T> node : nodes) {
            if (node.getId().equals(id)) {
                return nodes;
            }
            List<MenuNode<H, T>> inside = levelOf(node.getChildren(), id);
            if (inside != null) {
                return inside;
            }
        }
        return null;
    }

    /**
     * Makes the tree of the menu: a node for every item of the kind, the groups of their paths, the sub menu of the items that are
     * parents, and the order of every level.
     */
    private List<MenuNode<H, T>> tree(K kind, boolean phone) {
        Map<String, MenuNode<H, T>> nodes = new LinkedHashMap<>();
        for (I item : items.values()) {
            if (item.getKind() == kind && (!phone || item.isPhone())) {
                nodes.put(item.getKey(), new MenuNode<>(item, itemOrder.getOrDefault(item.getKey(), 0L)));
            }
        }
        List<MenuNode<H, T>> roots = new ArrayList<>();
        Map<String, MenuNode<H, T>> made = new HashMap<>();
        for (MenuNode<H, T> node : nodes.values()) {
            MenuItemDefinition<?, H, T, ?> item = node.getItem();
            if (item.getParent() != null) {
                // the sub menu of a parent that is not there has no place
                MenuNode<H, T> parent = nodes.get(item.getParent());
                if (parent != null && parent != node) {
                    parent.getChildren().add(node);
                }
                continue;
            }
            List<MenuNode<H, T>> level = groupLevel(kind, phone, item.getPath(), roots, made);
            if (level != null) {
                level.add(node);
            }
        }
        // what hangs under a parent that is itself lost (a cycle) is not reachable from the roots and is gone with it
        prune(roots);
        order(kind, roots);
        return roots;
    }

    // the level of the group of the path, making the groups on the way; null for a group that the phone does not show
    private List<MenuNode<H, T>> groupLevel(K kind, boolean phone, List<String> names, List<MenuNode<H, T>> roots,
                                            Map<String, MenuNode<H, T>> made) {
        List<MenuNode<H, T>> level = roots;
        for (int i = 0; i < names.size(); i++) {
            String path = MenuPath.join(names, i + 1);
            MenuNode<H, T> group = made.get(path);
            if (group == null) {
                MenuGroup<K> registered = groups.get(groupId(kind, path));
                if (phone && registered != null && !registered.isPhone()) {
                    return null;
                }
                group = new MenuNode<>(path, names.get(i), registered);
                made.put(path, group);
                level.add(group);
            }
            level = group.getChildren();
        }
        return level;
    }

    // the groups with nothing in them are no menu
    private static <H, T> void prune(List<MenuNode<H, T>> nodes) {
        for (MenuNode<H, T> node : new ArrayList<>(nodes)) {
            prune(node.getChildren());
            if (node.isGroup() && node.getChildren().isEmpty()) {
                nodes.remove(node);
            }
        }
    }

    // a group goes where it was registered or where its first entry goes
    private long orderOf(K kind, MenuNode<H, T> node) {
        if (!node.isGroup()) {
            return node.order();
        }
        long order = groupOrder.getOrDefault(groupId(kind, node.getId()), Long.MAX_VALUE);
        for (MenuNode<H, T> child : node.getChildren()) {
            order = Math.min(order, orderOf(kind, child));
        }
        return order;
    }

    private void order(K kind, List<MenuNode<H, T>> level) {
        for (MenuNode<H, T> node : level) {
            node.order(orderOf(kind, node));
            order(kind, node.getChildren());
        }
        List<MenuNode<H, T>> unplaced = level.stream().filter(node -> node.position().type() == MenuPosition.Type.DEFAULT)
                .sorted(Comparator.comparingLong(MenuNode::order)).collect(Collectors.toList());
        List<MenuNode<H, T>> placed = level.stream().filter(node -> node.position().type() != MenuPosition.Type.DEFAULT)
                .sorted(Comparator.comparingLong(MenuNode::order)).toList();
        List<MenuNode<H, T>> result = new ArrayList<>(unplaced);
        List<MenuNode<H, T>> last = new ArrayList<>();
        List<MenuNode<H, T>> relative = new ArrayList<>();
        int first = 0;
        for (MenuNode<H, T> node : placed) {
            MenuPosition position = node.position();
            switch (position.type()) {
                case FIRST -> result.add(first++, node);
                case LAST -> last.add(node);
                case INDEX -> result.add(Math.min(position.index(), result.size()), node);
                default -> relative.add(node);
            }
        }
        // before / after an entry: the anchor may itself be one that is placed (an entry after an entry after another), so go on while
        // something finds its anchor
        Map<String, Integer> after = new HashMap<>();
        boolean progress = true;
        while (!relative.isEmpty() && progress) {
            progress = false;
            for (MenuNode<H, T> node : new ArrayList<>(relative)) {
                String anchor = node.position().anchor();
                int at = indexOf(result, anchor);
                if (at < 0) {
                    continue;
                }
                if (node.position().type() == MenuPosition.Type.BEFORE) {
                    result.add(at, node);
                } else {
                    int offset = after.merge(anchor, 1, Integer::sum);
                    result.add(at + offset, node);
                }
                relative.remove(node);
                progress = true;
            }
        }
        // an anchor that is not there
        result.addAll(relative);
        result.addAll(last);
        level.clear();
        level.addAll(result);
    }

    private static <H, T> int indexOf(List<MenuNode<H, T>> nodes, String id) {
        for (int i = 0; i < nodes.size(); i++) {
            if (nodes.get(i).getId().equals(id)) {
                return i;
            }
        }
        return -1;
    }
}
