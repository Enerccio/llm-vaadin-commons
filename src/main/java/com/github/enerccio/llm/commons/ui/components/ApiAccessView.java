package com.github.enerccio.llm.commons.ui.components;

import com.flowingcode.vaadin.addons.fontawesome.FontAwesome.Solid;
import com.github.enerccio.llm.commons.CssStyles;
import com.github.enerccio.llm.commons.api.ApiConfiguration;
import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.widgets.Notification;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.formlayout.FormLayout;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.component.textfield.IntegerField;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

/**
 * Administration → API access: which ways clients may sign in to the HTTP API (keys, the OAuth device login), whether every user
 * may use it, and how long the tokens of clients live. No auth is not here: it is the configuration's
 * ({@link ApiConfiguration#isNoAuth()}), shown when it is on. Saved by its own button. An application adds it to its
 * administration as a tab.
 */
@Configurable
public class ApiAccessView extends VerticalLayout {

    @Autowired
    private Localization loc;

    @Autowired
    private ApiAccessService apiAccessService;

    private Checkbox tokens;
    private Checkbox oauth;
    private Checkbox everyone;
    private IntegerField accessMinutes;
    private IntegerField refreshDays;
    private boolean built;

    /** The view of the administrator's choices. */
    public ApiAccessView() {
        setWidthFull();
        // texts need the injected localization, which is there only after the constructor
        addAttachListener(e -> {
            if (!built) {
                built = true;
                build();
            }
            load();
        });
    }

    private void build() {
        Span help = new Span(loc.getValue(L.HELP_API_LOGIN_METHODS));
        help.addClassName(CssStyles.HINT_TEXT);
        ApiConfiguration configuration = apiAccessService.configuration();
        Span noAuth = new Span(String.format(loc.getValue(L.HELP_NO_AUTH),
                StringUtils.defaultIfBlank(configuration.getNoAuthUser(), loc.getValue(L.LABEL_FIRST_ADMINISTRATOR))));
        noAuth.addClassName(CssStyles.TEXT_ERROR);
        noAuth.setVisible(configuration.isNoAuth());

        tokens = new Checkbox(loc.getValue(L.LABEL_API_KEYS));
        oauth = new Checkbox(loc.getValue(L.LABEL_ALLOW_DEVICE_LOGIN));
        everyone = new Checkbox(loc.getValue(L.LABEL_API_FOR_EVERYONE));
        accessMinutes = new IntegerField(loc.getValue(L.LABEL_ACCESS_TOKEN_MINUTES));
        accessMinutes.setMin(5);
        accessMinutes.setStepButtonsVisible(true);
        refreshDays = new IntegerField(loc.getValue(L.LABEL_REFRESH_TOKEN_DAYS));
        refreshDays.setMin(1);
        refreshDays.setStepButtonsVisible(true);
        oauth.addValueChangeListener(e -> refreshDays.setEnabled(e.getValue()));

        FormLayout form = new FormLayout(tokens, oauth, everyone, accessMinutes, refreshDays);
        form.setResponsiveSteps(new FormLayout.ResponsiveStep("0", 1), new FormLayout.ResponsiveStep("40em", 2));

        Button save = new Button(loc.getValue(L.LABEL_SAVE), Solid.SAVE.create(), e -> save());
        save.addThemeVariants(ButtonVariant.LUMO_PRIMARY);

        add(help, noAuth, form, save);
    }

    private void load() {
        try {
            ApiAccess access = apiAccessService.get();
            tokens.setValue(access.tokens());
            oauth.setValue(access.oauth());
            everyone.setValue(access.everyone());
            accessMinutes.setValue(access.accessTokenMinutes());
            refreshDays.setValue(access.refreshTokenDays());
            refreshDays.setEnabled(access.oauth());
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    void save() {
        try {
            ApiAccess before = apiAccessService.get();
            apiAccessService.save(new ApiAccess(tokens.getValue(), oauth.getValue(), everyone.getValue(),
                    accessMinutes.getValue() == null ? before.accessTokenMinutes() : accessMinutes.getValue(),
                    refreshDays.getValue() == null ? before.refreshTokenDays() : refreshDays.getValue()));
            load();
            Notification.success(loc.getValue(L.MSG_SETTINGS_SAVED));
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    // for tests

    Checkbox getTokens() {
        return tokens;
    }

    Checkbox getOauth() {
        return oauth;
    }

    Checkbox getEveryone() {
        return everyone;
    }
}
