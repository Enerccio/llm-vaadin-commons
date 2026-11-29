package com.github.enerccio.llm.commons.ui.menu;

import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.icon.Icon;

import java.util.ArrayList;
import java.util.List;

/**
 * An entry of a {@link MenuDefinition}: an item, or a group that holds the entries of its sub menu, in the order they are shown.
 * An item that is the {@link MenuItemDefinition#parent parent} of others holds them too.
 *
 * @param <H> the host of the menu
 * @param <T> the target of the menu
 */
public final class MenuNode<H, T> {

    private final String id;
    private final MenuItemDefinition<?, H, T, ?> item;
    private final MenuGroup<?> group;
    private final String name;
    private final List<MenuNode<H, T>> children = new ArrayList<>();
    private long order;

    MenuNode(MenuItemDefinition<?, H, T, ?> item, long order) {
        this.id = item.getKey();
        this.item = item;
        this.group = null;
        this.name = null;
        this.order = order;
    }

    MenuNode(String path, String name, MenuGroup<?> group) {
        this.id = path;
        this.item = null;
        this.group = group;
        this.name = name;
        this.order = Long.MAX_VALUE;
    }

    /**
     * The key of the item or the path of the group, what a {@link MenuPosition} refers to.
     */
    public String getId() {
        return id;
    }

    /** Whether the node is a group (it has no item). */
    public boolean isGroup() {
        return item == null;
    }

    /**
     * The item, null for a group.
     */
    public MenuItemDefinition<?, H, T, ?> getItem() {
        return item;
    }

    /** The nodes under this one. */
    public List<MenuNode<H, T>> getChildren() {
        return children;
    }

    /** The text of the node for the host and the target. */
    public String getText(Localization loc, H host, T target) {
        if (item != null) {
            return item.getText(loc, host, target);
        }
        String text = group == null ? null : group.getText(loc);
        return text == null ? name : text;
    }

    Icon createIcon() {
        return item != null ? item.createIcon() : group == null ? null : group.createIcon();
    }

    boolean hasSeparatorAfter() {
        return item != null ? item.hasSeparatorAfter() : group != null && group.hasSeparatorAfter();
    }

    MenuPosition position() {
        return item != null ? item.getPosition() : group == null ? MenuPosition.DEFAULT : group.getPosition();
    }

    MenuGroup<?> group() {
        return group;
    }

    long order() {
        return order;
    }

    void order(long order) {
        this.order = order;
    }
}
