package com.github.enerccio.llm.commons.ui.menu;

import com.github.enerccio.llm.commons.loc.LocalizationKey;
import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.icon.Icon;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The text and the icon of a group of a menu, a sub menu that the paths of the items make
 * ({@link MenuItemDefinition#path}). A group needs no registration: without one it shows the last name of its path. Registering it
 * ({@link MenuRegistry#group}) gives it a translated text, an icon and a place among its siblings.
 *
 * @param <K> the enum of the menus
 */
public final class MenuGroup<K extends Enum<K>> {

    private final K kind;
    private final String path;
    private final Function<Localization, String> label;
    private Supplier<Icon> icon;
    private MenuPosition position = MenuPosition.DEFAULT;
    private boolean separatorAfter;
    private boolean phone = true;

    public MenuGroup(K kind, String path, Function<Localization, String> label) {
        this.kind = kind;
        this.path = path;
        this.label = label;
    }

    public static <K extends Enum<K>> MenuGroup<K> of(K kind, String path, LocalizationKey label) {
        return new MenuGroup<>(kind, path, loc -> loc.getValue(label));
    }

    /**
     * The icon in front of the text, a new one for every menu the group is shown in.
     */
    public MenuGroup<K> icon(Supplier<Icon> icon) {
        this.icon = icon;
        return this;
    }

    /**
     * Where the group stands among the entries of the level it is in.
     */
    public MenuGroup<K> position(MenuPosition position) {
        this.position = position == null ? MenuPosition.DEFAULT : position;
        return this;
    }

    /**
     * A line between the group and the entry after it.
     */
    public MenuGroup<K> separatorAfter() {
        this.separatorAfter = true;
        return this;
    }

    /**
     * Whether the phone shows the group too (default yes).
     */
    public MenuGroup<K> phone(boolean phone) {
        this.phone = phone;
        return this;
    }

    public K getKind() {
        return kind;
    }

    /**
     * The path of the group, which is its identity.
     */
    public String getPath() {
        return path;
    }

    public String getText(Localization loc) {
        return label == null ? null : label.apply(loc);
    }

    public Icon createIcon() {
        return icon == null ? null : icon.get();
    }

    public MenuPosition getPosition() {
        return position;
    }

    public boolean hasSeparatorAfter() {
        return separatorAfter;
    }

    public boolean isPhone() {
        return phone;
    }

    /**
     * The names of the path, outermost first.
     */
    public List<String> names() {
        return MenuPath.parse(path);
    }
}
