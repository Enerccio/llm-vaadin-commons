package com.github.enerccio.llm.commons.domain.security.service.impl;

import com.github.enerccio.llm.commons.api.ApiConfiguration;
import com.github.enerccio.llm.commons.domain.model.impl.settings.AppSettings;
import com.github.enerccio.llm.commons.domain.security.AdminGuard;
import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.service.SettingService;
import com.github.enerccio.llm.commons.domain.traits.CommonTx;
import com.github.enerccio.llm.commons.domain.traits.CommonTxReadOnly;
import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * {@link ApiAccessService} on the application's settings ({@code AppSettings}, attribute {@code <id>.api_access}). The defaults an
 * application wants (for example the device login on) are the bean's properties {@code defaultOauth}, {@code defaultTokens} and
 * {@code defaultEveryone}.
 */
public class ApiAccessServiceImpl implements ApiAccessService {

    private static final Logger log = LoggerFactory.getLogger(ApiAccessServiceImpl.class);

    @Autowired
    private SettingService settingService;

    @Autowired
    private AdminGuard adminGuard;

    @Autowired
    private UserService userService;

    @Autowired(required = false)
    private ApiConfiguration configuration;

    private final Gson gson = new Gson();

    private ApiAccess defaults = ApiAccess.DEFAULT;

    /** The name of the attribute of the application's settings. */
    static String key() {
        return BuildInfo.current().setting("api_access");
    }

    /** Whether keys are offered until the administrator chooses. */
    public void setDefaultTokens(boolean tokens) {
        defaults = new ApiAccess(tokens, defaults.oauth(), defaults.everyone(), defaults.accessTokenMinutes(), defaults.refreshTokenDays());
    }

    /** Whether the device login is offered until the administrator chooses. */
    public void setDefaultOauth(boolean oauth) {
        defaults = new ApiAccess(defaults.tokens(), oauth, defaults.everyone(), defaults.accessTokenMinutes(), defaults.refreshTokenDays());
    }

    /** Whether every user may use the API until the administrator chooses. */
    public void setDefaultEveryone(boolean everyone) {
        defaults = new ApiAccess(defaults.tokens(), defaults.oauth(), everyone, defaults.accessTokenMinutes(), defaults.refreshTokenDays());
    }

    @Override
    @CommonTxReadOnly
    public ApiAccess get() throws Exception {
        AppSettings settings = settingService.getOrCreateApp(AppSettings.class);
        JsonObject attributes = settings.getAttributes();
        if (attributes != null && attributes.has(key())) {
            ApiAccess access = gson.fromJson(attributes.get(key()), ApiAccess.class);
            if (access != null) {
                // through the constructor, so the limits apply to what was stored too
                return new ApiAccess(access.tokens(), access.oauth(), access.everyone(), access.accessTokenMinutes(),
                        access.refreshTokenDays());
            }
        }
        return defaults;
    }

    @Override
    @CommonTx
    public void save(ApiAccess access) throws Exception {
        adminGuard.requireAdmin();
        AppSettings settings = settingService.getOrCreateApp(AppSettings.class);
        JsonObject attributes = settings.getAttributes();
        if (attributes == null) {
            attributes = new JsonObject();
            settings.setAttributes(attributes);
        }
        attributes.add(key(), gson.toJsonTree(access));
        settingService.save(settings);
    }

    @Override
    public ApiConfiguration configuration() {
        if (configuration == null) {
            configuration = new ApiConfiguration();
        }
        return configuration;
    }

    @Override
    public List<AuthMethod> methods() throws Exception {
        ApiAccess access = get();
        List<AuthMethod> methods = new ArrayList<>();
        if (access.oauth()) {
            methods.add(AuthMethod.OAUTH);
        }
        if (access.tokens()) {
            methods.add(AuthMethod.TOKEN);
        }
        if (configuration().isNoAuth()) {
            methods.add(AuthMethod.NONE);
        }
        return methods;
    }

    @Override
    @CommonTxReadOnly
    public User localUser() throws Exception {
        String login = configuration().getNoAuthUser();
        if (login != null) {
            User user = userService.findByName(login);
            if (user == null || user.isDeleted()) {
                log.warn("API: the user of no auth ({}) does not exist", login);
                return null;
            }
            return user;
        }
        return userService.findAll().stream().filter(u -> u.isAdmin() && !u.isDeleted()).min(Comparator.comparing(User::getId))
                .orElse(null);
    }
}
