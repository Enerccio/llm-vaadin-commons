package com.github.enerccio.llm.commons.ui.menu;

import com.github.enerccio.llm.commons.loc.Localization;
import com.vaadin.flow.component.icon.Icon;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.*;

/**
 * The definition of an item of one of the menus of an editor, registered in a {@link MenuRegistry}: its key,
 * its text, what it does, when it is shown, and the key combination it has until the user changes it. Every item that has an action
 * gets a row in the key bindings of the user settings, whether it has a default key or not.
 * <p>
 * The callbacks take the host, the editor the menus belong to ({@code H}), and, for the menus of an item of the editor, that item's
 * target ({@code T}; null in a menu of the host itself, whose items have a host action). An item with {@link #parent} is an item of the sub menu of the item
 * with that key (which has no action of its own); the text, the visibility and the state of an item are worked out each time its menu
 * opens, so a sub menu can have items that come and go.
 * <p>
 * An application subclasses it once for its host and target, with static factories that call the constructor, so its code and its
 * extensions name its own type:
 *
 * <pre>{@code
 * public final class DocumentMenuItem extends MenuItemDefinition<DocumentMenu, DocumentEditor, Paragraph, DocumentMenuItem> {
 *     private DocumentMenuItem(String key, DocumentMenu kind, Function<Localization, String> label,
 *                              Consumer<DocumentEditor> hostAction, BiConsumer<DocumentEditor, Paragraph> targetAction) {
 *         super(key, kind, label, hostAction, targetAction);
 *     }
 *     public static DocumentMenuItem tools(String key, Function<Localization, String> label, Consumer<DocumentEditor> action) {
 *         return new DocumentMenuItem(key, DocumentMenu.TOOLS, label, action, null);
 *     }
 *     protected DocumentMenuItem self() { return this; }
 * }
 * }</pre>
 *
 * @param <K> the enum of the menus of the application (the menu of the editor, the menu of a paragraph, ...)
 * @param <H> the host: the editor the menus belong to
 * @param <T> the target: what the menu of an item and of its text is for
 * @param <S> the subclass, which the builder methods return
 */
public abstract class MenuItemDefinition<K extends Enum<K>, H, T, S extends MenuItemDefinition<K, H, T, S>> {

    /**
     * The text of an item for the host and the target it is shown for (the target is null in a menu of the host).
     */
    @FunctionalInterface
    public interface ContextLabel<H, T> {
        /** The text of the item. */
        String get(Localization loc, H host, T target);
    }

    /**
     * The id of the action whose key an item shows, given what the item is shown for.
     */
    @FunctionalInterface
    public interface ContextAction<H, T> {
        /** The id of the action. */
        String get(H host, T target);
    }

    /**
     * One entry of the sub menu of an item whose entries are worked out each time its menu opens ({@link #choices}).
     *
     * @param text    what the entry says
     * @param checked whether it is the current one (shown ticked)
     * @param action  what choosing it does
     */
    public record Choice(String text, boolean checked, Runnable action) {
    }

    private final String key;
    private final K kind;
    private final Function<Localization, String> label;
    private final Consumer<H> hostAction;
    private final BiConsumer<H, T> targetAction;

    private ContextLabel<H, T> contextLabel;
    private Function<H, List<Choice>> choices;
    private Supplier<Icon> icon;
    private String actionId;
    private String defaultKey;
    private boolean phone = true;
    private String parent;
    private List<String> path = List.of();
    private MenuPosition position = MenuPosition.DEFAULT;
    private boolean separatorAfter;
    private BiPredicate<H, T> visible = (host, target) -> true;
    private BiPredicate<H, T> enabled = (host, target) -> true;
    private Predicate<H> checked;
    private ContextAction<H, T> hintAction;
    private volatile boolean retired;

    /**
     * @param key          identifies the item, an extension prefixes it with its name
     * @param kind         the menu it is in
     * @param label        its text, and the name of its action in the key bindings
     * @param hostAction   what it does in a menu of the host, null for none
     * @param targetAction what it does in the menu of a target or of its text, null for none (an item with neither only holds a
     *                     sub menu)
     */
    protected MenuItemDefinition(String key, K kind, Function<Localization, String> label,
                                 Consumer<H> hostAction, BiConsumer<H, T> targetAction) {
        this.key = Objects.requireNonNull(key, "key");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.label = Objects.requireNonNull(label, "label");
        this.hostAction = hostAction;
        this.targetAction = targetAction;
        this.actionId = hostAction == null && targetAction == null ? null : "menu." + key;
    }

    /**
     * This item as its subclass, for the builder methods.
     */
    protected abstract S self();

    /**
     * The text and the path of an item named by a path ({@code "Whatever/Is/Plugin"} is the item Plugin in the group Is of the group
     * Whatever; a slash in a name is written {@code \/}): for a factory of an item whose text is not translated. Index 0 is the text
     * (the key when the path is blank), index 1 the path of its group.
     */
    protected static String[] splitName(String key, String name) {
        List<String> names = MenuPath.parse(name);
        String text = names.isEmpty() ? key : names.removeLast();
        return new String[]{text, MenuPath.join(names)};
    }

    /**
     * The text of the item when it depends on the target ("Edit" or "Save"); the plain label stays the name of the action in the key
     * bindings.
     */
    public S contextLabel(ContextLabel<H, T> contextLabel) {
        this.contextLabel = contextLabel;
        return self();
    }

    /**
     * Makes the item hold a sub menu of entries the host works out each time the menu is refreshed (entries that come and go), in the
     * order given; the entries are check box items. The item has no action of its own.
     */
    public S choices(Function<H, List<Choice>> choices) {
        this.choices = choices;
        return self();
    }

    /**
     * The icon in front of the text, a new one for every menu the item is shown in.
     */
    public S icon(Supplier<Icon> icon) {
        this.icon = icon;
        return self();
    }

    /**
     * The id of the action in the key bindings (default {@code "menu." + key}), to keep the id a user already has a key stored for, or to
     * make two items (a target menu and a text menu item) one action.
     */
    public S actionId(String actionId) {
        this.actionId = actionId;
        return self();
    }

    /**
     * The key combination the item has until the user changes it (see {@code KeyCombo}), null for none (the default).
     */
    public S defaultKey(String defaultKey) {
        this.defaultKey = defaultKey;
        return self();
    }

    /**
     * Whether the phone shows the item too (default yes).
     */
    public S phone(boolean phone) {
        this.phone = phone;
        return self();
    }

    /**
     * Makes the item an item of the sub menu of the item with this key (of the same kind).
     */
    public S parent(String parentKey) {
        this.parent = parentKey;
        return self();
    }

    /**
     * Puts the item into a group of the menu: the names of the groups, outermost first, separated by {@code /} ({@code "Whatever/Is"}
     * shows the item as Whatever, Is, the item). The groups are made when a menu is built, extensions that name the same group share it;
     * to translate the name of a group or to give it an icon see {@link MenuRegistry#group}, without that it shows the name as it is.
     * A blank path (the default) is the top level. Ignored for an item that has a {@link #parent}.
     */
    public S path(String path) {
        this.path = MenuPath.parse(path);
        return self();
    }

    /**
     * Where the item stands among the entries of its group (default: after the ones registered before it).
     */
    public S position(MenuPosition position) {
        this.position = position == null ? MenuPosition.DEFAULT : position;
        return self();
    }

    /**
     * A line between this item and the one after it in its group. It is shown only when the item is and an entry follows it that is,
     * so a menu never starts or ends with a line.
     */
    public S separatorAfter() {
        this.separatorAfter = true;
        return self();
    }

    /**
     * When the item is shown; asked every time the menu opens (and after an item of the menu ran). The target is null in a menu of
     * the host.
     */
    public S visibleWhen(BiPredicate<H, T> visible) {
        this.visible = visible;
        return self();
    }

    /**
     * When the item can be chosen; asked as {@link #visibleWhen}.
     */
    public S enabledWhen(BiPredicate<H, T> enabled) {
        this.enabled = enabled;
        return self();
    }

    /**
     * Makes the item a check box item, ticked when the predicate says so (the action switches the thing the predicate asks).
     */
    public S checkedWhen(Predicate<H> checked) {
        this.checked = checked;
        return self();
    }

    /**
     * The action whose key the item shows, when that is not its own (an edit item shows the key of saving while the text is edited).
     */
    public S hintAction(ContextAction<H, T> hintAction) {
        this.hintAction = hintAction;
        return self();
    }

    /** The key of the item. */
    public String getKey() {
        return key;
    }

    /** The kind of menu. */
    public K getKind() {
        return kind;
    }

    /**
     * The name of the action in the key bindings.
     */
    public String getLabel(Localization loc) {
        return label.apply(loc);
    }

    /**
     * The text of the item for what it is shown for.
     */
    public String getText(Localization loc, H host, T target) {
        return contextLabel == null ? label.apply(loc) : contextLabel.get(loc, host, target);
    }

    /** A new icon of the item, {@code null} when it has none. */
    public Icon createIcon() {
        return icon == null ? null : icon.get();
    }

    /**
     * The id of the action in the key bindings, null for an item that only holds a sub menu.
     */
    public String getActionId() {
        return actionId;
    }

    /** The default key combination of the item's action, {@code null} when it has none. */
    public String getDefaultKey() {
        return defaultKey;
    }

    /** Whether the item is shown on the phone. */
    public boolean isPhone() {
        return phone;
    }

    /** The path of the group the item is in, {@code null} for the top level. */
    public String getParent() {
        return parent;
    }

    /**
     * The names of the groups the item is in, outermost first.
     */
    public List<String> getPath() {
        return new ArrayList<>(path);
    }

    /** The position of the item in its level. */
    public MenuPosition getPosition() {
        return position;
    }

    /** Whether a line follows the item. */
    public boolean hasSeparatorAfter() {
        return separatorAfter;
    }

    /** Whether the item does something (it may only hold a sub menu). */
    public boolean hasAction() {
        return hostAction != null || targetAction != null;
    }

    /** Whether the item has a sub menu of choices. */
    public boolean hasChoices() {
        return choices != null;
    }

    /**
     * The entries of the sub menu of the item for the host, empty when it has none.
     */
    public List<Choice> getChoices(H host) {
        List<Choice> entries = choices == null ? null : choices.apply(host);
        return entries == null ? List.of() : entries;
    }

    /** Whether the item can be ticked. */
    public boolean isCheckable() {
        return checked != null;
    }

    /** Whether the item is ticked for the host. */
    public boolean isChecked(H host) {
        return checked != null && checked.test(host);
    }

    /**
     * Whether the item was unregistered: the menus that were built with it do not show it any more and it does nothing.
     */
    public boolean isRetired() {
        return retired;
    }

    void retire() {
        retired = true;
    }

    /** Whether the item is shown for the host and the target; never once its owner unregistered it. */
    public boolean isVisible(H host, T target) {
        return !retired && visible.test(host, target);
    }

    /** Whether the item is enabled for the host and the target. */
    public boolean isEnabled(H host, T target) {
        return enabled.test(host, target);
    }

    /**
     * The id of the action whose key the item shows, null for none.
     */
    public String getHintAction(H host, T target) {
        return hintAction == null ? actionId : hintAction.get(host, target);
    }

    /**
     * Does what the item says.
     */
    public void run(H host, T target) {
        if (retired) {
            return;
        }
        if (hostAction != null) {
            hostAction.accept(host);
        } else if (targetAction != null) {
            targetAction.accept(host, target);
        }
    }
}
