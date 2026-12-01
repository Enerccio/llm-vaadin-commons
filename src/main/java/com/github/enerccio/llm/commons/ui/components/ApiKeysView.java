package com.github.enerccio.llm.commons.ui.components;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.UIConstants;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.model.ApiKeyKind;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.ApiScopes;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.ui.dialogs.DeviceApprovalDialog;
import com.github.enerccio.llm.commons.ui.dialogs.PairDeviceDialog;
import com.github.enerccio.llm.commons.domain.security.model.ApiKey;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService.CreatedKey;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.JavascriptLibrary;
import com.github.enerccio.llm.commons.ui.dialogs.ConfirmDialog;
import com.github.enerccio.llm.commons.ui.widgets.DialogFocus;
import com.github.enerccio.llm.commons.ui.widgets.DialogShortcuts;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.grid.Grid;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.HorizontalLayout;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.checkbox.CheckboxGroup;
import com.vaadin.flow.component.checkbox.CheckboxGroupVariant;
import com.vaadin.flow.component.textfield.IntegerField;
import com.vaadin.flow.component.textfield.TextField;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.text.DateFormat;
import java.util.Date;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The credentials of the HTTP API of the current user, in the user settings: the keys and the connected clients (devices approved
 * with the OAuth device login, clients on the server's own machine), a new key (shown once, to copy), changing the name, scopes
 * and expiry of a key, connecting a device by its code ({@link DeviceApprovalDialog}) or by a QR code ({@link PairDeviceDialog})
 * while the administrator offers the device login, and revoking a key or a client. The changes are stored at once, not by the Save
 * of the settings. A user who may not use the API sees why.
 */
@Configurable
public class ApiKeysView extends VerticalLayout {
    private static final Logger log = LoggerFactory.getLogger(ApiKeysView.class);

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private AdminGuard adminGuard;

    @Autowired
    private ApiAccessService apiAccessService;

    @Autowired
    private Localization loc;

    @Autowired
    private User currentUser;

    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private final Grid<ApiKey> grid = new Grid<>(ApiKey.class, false);
    private boolean built;

    /** The view of the user's API keys. */
    public ApiKeysView() {
        setSizeFull();
        setPadding(false);
        // texts need the injected localization, which is there only after the constructor
        addAttachListener(e -> {
            if (!built) {
                built = true;
                build();
            }
            refresh();
        });
    }

    private void build() {
        add(new Span(loc.getValue(L.MSG_API_KEYS_INFO)));
        if (!mayUseApi()) {
            add(new Span(loc.getValue(L.MSG_API_NOT_ALLOWED)));
            return;
        }
        ApiAccess access = access();
        HorizontalLayout buttons = new HorizontalLayout();
        if (access.tokens()) {
            buttons.add(new Button(loc.getValue(L.LABEL_NEW_API_KEY), Solid.PLUS.create(), e -> openCreateDialog()));
        } else {
            add(new Span(loc.getValue(L.MSG_API_KEYS_OFF)));
        }
        if (access.oauth()) {
            buttons.add(new Button(loc.getValue(L.LABEL_PAIR_DEVICE), Solid.QRCODE.create(), e -> {
                PairDeviceDialog dialog = new PairDeviceDialog(this::refresh);
                dialog.create();
                dialog.open();
            }));
            buttons.add(new Button(loc.getValue(L.LABEL_CONNECT_DEVICE), Solid.LINK.create(), e -> {
                DeviceApprovalDialog dialog = new DeviceApprovalDialog(null, this::refresh);
                dialog.create();
                dialog.open();
            }));
        }
        if (buttons.getComponentCount() > 0) {
            add(buttons);
        }

        DateFormat format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        grid.setSizeFull();
        grid.addColumn(ApiKey::getName)
                .setHeader(loc.getValue(L.LABEL_NAME))
                .setSortable(true)
                .setFlexGrow(1);
        grid.addColumn(key -> ApiKeyService.tokenStart(key.getKind()) + key.getKeyPrefix() + "_…")
                .setHeader(loc.getValue(L.LABEL_KEY))
                .setFlexGrow(0).setWidth(UIConstants.TOOL_COLUMN_SIZE_GIANT);
        grid.addColumn(key -> key.getKind() == ApiKeyKind.KEY ? scopesText(key.getScopes()) : kindText(key.getKind()))
                .setHeader(loc.getValue(L.LABEL_ACCESS))
                .setFlexGrow(1);
        grid.addColumn(key -> date(format, key.getCreation(), ""))
                .setHeader(loc.getValue(L.LABEL_CREATED))
                .setFlexGrow(0).setWidth(UIConstants.DATE_COLUMN_SIZE);
        grid.addColumn(key -> date(format, key.getExpires(), loc.getValue(L.LABEL_NEVER)))
                .setHeader(loc.getValue(L.LABEL_EXPIRES))
                .setFlexGrow(0).setWidth(UIConstants.DATE_COLUMN_SIZE);
        grid.addColumn(key -> date(format, key.getLastUsed(), ""))
                .setHeader(loc.getValue(L.LABEL_LAST_USED))
                .setFlexGrow(0).setWidth(UIConstants.DATE_COLUMN_SIZE);
        grid.addComponentColumn(key -> {
                    if (key.getKind() != ApiKeyKind.KEY) {
                        return new Span();
                    }
                    Button edit = new Button(Solid.PEN.create(), e -> openKeyDialog(key));
                    edit.addThemeVariants(ButtonVariant.LUMO_TERTIARY);
                    edit.setTooltipText(loc.getValue(L.LABEL_EDIT));
                    edit.setAriaLabel(loc.getValue(L.LABEL_EDIT));
                    return edit;
                })
                .setFlexGrow(0).setWidth(UIConstants.TOOL_COLUMN_SIZE);
        grid.addComponentColumn(key -> {
                    Button revoke = new Button(Solid.TRASH.create(), e -> confirmRevoke(key));
                    revoke.addThemeVariants(ButtonVariant.LUMO_ERROR, ButtonVariant.LUMO_TERTIARY);
                    revoke.setTooltipText(loc.getValue(L.LABEL_REVOKE));
                    revoke.setAriaLabel(loc.getValue(L.LABEL_REVOKE));
                    return revoke;
                })
                .setFlexGrow(0).setWidth(UIConstants.TOOL_COLUMN_SIZE);
        add(grid);
        setFlexGrow(1, grid);
    }

    /** Loads the keys again, once the view is built and shown. */
    public void refresh() {
        if (!built || grid.getParent().isEmpty()) {
            return;
        }
        try {
            grid.setItems(apiKeyService.findClientsForUser());
        } catch (Exception e) {
            log.error("Cannot load the API keys", e);
            Notification.error(e.getMessage());
        }
    }

    private void openCreateDialog() {
        openKeyDialog(null);
    }

    /**
     * The dialog of a new key ({@code existing} null) or of a key to change: the name, the scopes and the expiry in days from now.
     * For a key to change the days are those left (rounded up); an expiry that is not touched stays exactly as it is, so a key that
     * expired already keeps its expiry when only its name or scopes change.
     */
    private void openKeyDialog(ApiKey existing) {
        Dialog dialog = new Dialog();
        dialog.setHeaderTitle(existing == null ? loc.getValue(L.LABEL_NEW_API_KEY) : existing.getName());

        TextField name = new TextField(loc.getValue(L.LABEL_NAME));
        name.setWidthFull();
        name.setRequired(true);
        name.setMaxLength(100);

        CheckboxGroup<ApiScope> access = new CheckboxGroup<>(loc.getValue(L.LABEL_ACCESS));
        access.setHelperText(loc.getValue(L.HELP_API_ACCESS));
        access.addThemeVariants(CheckboxGroupVariant.LUMO_VERTICAL);
        access.setWidthFull();
        boolean admin = isAdmin();
        Set<ApiScope> had = existing == null ? Set.of() : existing.getScopes();
        // a scope the key has stays visible, so saving does not drop it silently
        access.setItems(ApiScope.values().stream().filter(scope -> admin || !scope.isAdministration() || had.contains(scope)).toList());
        access.setItemLabelGenerator(this::scopeText);

        IntegerField days = new IntegerField(loc.getValue(L.LABEL_EXPIRES_AFTER_DAYS));
        days.setHelperText(loc.getValue(L.HELP_EXPIRES_AFTER_DAYS));
        days.setMin(1);
        days.setWidthFull();

        Integer initialDays = null;
        if (existing == null) {
            access.setValue(Set.of(ApiScope.READ));
        } else {
            name.setValue(existing.getName());
            access.setValue(had);
            initialDays = daysLeft(existing.getExpires());
            days.setValue(initialDays);
        }
        Integer untouchedDays = initialDays;

        Button saveButton = new Button(loc.getValue(existing == null ? L.LABEL_CREATE_KEY : L.LABEL_SAVE), e -> {
            try {
                if (existing == null) {
                    CreatedKey created = apiKeyService.create(name.getValue(), access.getValue(), expiresIn(days.getValue()));
                    dialog.close();
                    refresh();
                    showCreated(created);
                } else {
                    Date expires = Objects.equals(days.getValue(), untouchedDays) ? existing.getExpires()
                            : expiresIn(days.getValue());
                    apiKeyService.update(existing.getUuid(), name.getValue(), access.getValue(), expires);
                    dialog.close();
                    refresh();
                }
            } catch (Exception ex) {
                Notification.warning(String.format(loc.getValue(existing == null ? L.ERROR_API_KEY_CREATE_FAILED
                        : L.ERROR_API_KEY_SAVE_FAILED), ex.getMessage()));
            }
        });
        saveButton.addThemeVariants(ButtonVariant.LUMO_PRIMARY);
        Button cancel = new Button(loc.getValue(L.LABEL_CANCEL), e -> dialog.close());

        VerticalLayout content = new VerticalLayout(name, access, days);
        content.setPadding(false);
        dialog.add(content);
        dialog.getFooter().add(cancel, saveButton);
        DialogFocus.onOpen(dialog, name);
        DialogShortcuts.submitWith(saveButton, name, days);
        dialog.open();
    }

    private static Date expiresIn(Integer days) {
        return days == null || days < 1 ? null : new Date(System.currentTimeMillis() + days * DAY_MS);
    }

    /** The whole days left until the expiry, rounded up; null for no expiry or one that has passed. */
    private static Integer daysLeft(Date expires) {
        if (expires == null) {
            return null;
        }
        long left = expires.getTime() - System.currentTimeMillis();
        return left <= 0 ? null : (int) Math.min(Integer.MAX_VALUE, (left + DAY_MS - 1) / DAY_MS);
    }

    private void showCreated(CreatedKey created) {
        Dialog dialog = new Dialog();
        dialog.setHeaderTitle(created.key().getName());
        dialog.setCloseOnOutsideClick(false);

        TextField token = new TextField(loc.getValue(L.LABEL_KEY));
        token.setValue(created.token());
        token.setReadOnly(true);
        token.setWidthFull();

        Button copy = new Button(loc.getValue(L.LABEL_COPY), Solid.COPY.create(),
                e -> JavascriptLibrary.copyToClipboard(e.getSource().getUI().orElseThrow().getPage(), created.token()));
        Button close = new Button(loc.getValue(L.LABEL_CLOSE), e -> dialog.close());
        close.addThemeVariants(ButtonVariant.LUMO_PRIMARY);

        VerticalLayout content = new VerticalLayout(new Span(loc.getValue(L.MSG_API_KEY_CREATED)), token);
        content.setPadding(false);
        dialog.add(content);
        dialog.getFooter().add(copy, close);
        dialog.open();
    }

    private void confirmRevoke(ApiKey key) {
        ConfirmDialog.show(String.format(loc.getValue(L.MSG_REVOKE_API_KEY), key.getName()), () -> {
            try {
                apiKeyService.revoke(key.getUuid());
            } catch (Exception e) {
                log.error("Cannot revoke the API key", e);
                Notification.error(e.getMessage());
            }
            refresh();
        });
    }

    private String scopeText(ApiScope scope) {
        return loc.getValue(scope.label());
    }

    private String scopesText(Set<ApiScope> scopes) {
        // a scope another one brings (write brings read) need not be said
        return ApiScopes.sorted(scopes).stream()
                .filter(scope -> scopes.stream().noneMatch(other -> other != scope && other.implies().contains(scope)))
                .map(this::scopeText).collect(Collectors.joining(", "));
    }

    private String kindText(ApiKeyKind kind) {
        return loc.getValue(switch (kind) {
            case KEY -> L.ENUM_API_KEY_KIND_KEY;
            case OAUTH, REFRESH -> L.ENUM_API_KEY_KIND_OAUTH;
            case LOCAL -> L.ENUM_API_KEY_KIND_LOCAL;
        });
    }

    private ApiAccess access() {
        try {
            return apiAccessService.get();
        } catch (Exception e) {
            log.error("Cannot read the API access", e);
            return ApiAccess.DEFAULT;
        }
    }

    private static String date(DateFormat format, Date date, String none) {
        return date == null ? none : format.format(date);
    }

    private boolean mayUseApi() {
        try {
            return apiKeyService.mayUseApi(currentUser);
        } catch (Exception e) {
            log.error("Cannot check the API permission", e);
            return false;
        }
    }

    private boolean isAdmin() {
        try {
            return adminGuard.isAdmin();
        } catch (Exception e) {
            return false;
        }
    }

}
