package com.github.enerccio.llm.commons.ui.main;

import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.bound.SessionManager;
import com.github.enerccio.llm.commons.domain.security.PersistedLoginInfo;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.domain.traits.*;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Localization;
import com.github.enerccio.llm.commons.ui.PageLanguage;
import com.github.enerccio.llm.commons.ui.dialogs.UserDialog;
import com.github.enerccio.llm.commons.ui.widgets.PermissiveLoginOverlay;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.github.enerccio.llm.commons.utils.UIUtils;
import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.login.LoginI18n;
import com.vaadin.flow.component.login.LoginOverlay;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.WrappedSession;
import jakarta.servlet.http.Cookie;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Configurable;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The base of an entry page that needs a login: it shows the login form (or the first user's form when there is none), logs in from the
 * remember me cookies, and logs out; the application's subclass supplies its texts and what happens after the login.
 */
@Configurable(preConstruction = true)
@Extendable
public abstract class LoginCheckRoute extends Div implements ApplicationEntryPoint {
    private static final Logger log = LoggerFactory.getLogger(LoginCheckRoute.class);

    private static final String ID = "UIRoot";
    /**
     * The locks under which the cookies of a login are checked, see {@link #authenticateFromCookie()}: a fixed number, a login takes
     * the one of its hash (the login of a cookie is anything a browser sends).
     */
    private static final Object[] COOKIE_LOCKS = new Object[64];

    static {
        for (int i = 0; i < COOKIE_LOCKS.length; i++) {
            COOKIE_LOCKS[i] = new Object();
        }
    }

    protected static final String PERSISTED_LOGIN_COOKIE_LOGIN = "_" + BuildInfo.current().getId() + "_rememberMe_login";
    protected static final String PERSISTED_LOGIN_COOKIE_IDENTIFIER = "_" + BuildInfo.current().getId() + "_rememberMe_identifier";
    protected static final String PERSISTED_LOGIN_COOKIE_SECRET = "_" + BuildInfo.current().getId() + "_rememberMe_secret";
    protected static final String PERSISTED_LOGIN_COOKIE_WAS_SAVED = "_" + BuildInfo.current().getId() + "_rememberMe_wasSaved";

    @Autowired
    protected Localization loc;

    @Autowired
    protected UserService userService;

    @Autowired
    private Configuration configuration;

    @Autowired
    protected SessionManager sessionManager;

    protected LoginOverlay loginOverlay;

    /**
     * Address the current request came from, for throttling failed logins.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = String.class))
    protected String clientAddress() {
        return UIUtils.clientAddress(configuration);
    }

    /**
     * A cookie value may not hold a space, a comma, a quote or a non-ASCII letter (RFC 6265), a login may.
     */
    static String encodeCookieLogin(String login) {
        return URLEncoder.encode(login, StandardCharsets.UTF_8).replace("+", "%20");
    }

    static String decodeCookieLogin(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }

    /** The title of the login form. */
    protected abstract String getAppTitle();
    /** The description of the login form. */
    protected abstract String getAppDescription();
    /** Whether the user name and the password are valid. */
    protected abstract boolean authenticate(String userName, String password) throws Exception;
    /** Opens the application for the user who logged in. */
    protected abstract void proceedWithLogin(String username);

    /** An entry page that needs a login. */
    public LoginCheckRoute() {
        setSizeFull();
        setId(ID);
    }

    /**
     * Shows the login form, the form of the first user when there is none, or enters the application when the session or the cookies have a
     * user.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "authUser", type = String.class),
                    @APILocals(name = "userDialog", type = UserDialog.class),
                    @APILocals(name = "e", type = Exception.class)})
    protected void showLogin() {
        try {
            // nobody is logged in yet: the login page in the browser's language
            PageLanguage.applyBrowserLanguage(UI.getCurrent(), loc);
            if (userService.existsUsers()) {
                String authUser = authenticatedSessionUser();
                if (authUser == null) {
                    authUser = authenticateFromCookie();
                }
                if (authUser == null) {
                    login();
                } else {
                    performLogin(authUser);
                }
            } else {
                UserDialog userDialog = new UserDialog(false);
                userDialog.setFirstTime(true);
                userDialog.setOnSave(() -> {
                    UI.getCurrent().getPage().reload();
                });
                userDialog.create();
                userDialog.open();
                onAttach(new AttachEvent(UI.getCurrent(), false));
            }
        } catch (Exception e) {
            UIUtils.internalServerError(loc, e);
        }
    }

    /**
     * Login of the user that is already logged in this session (the page was reloaded), {@code null} when nobody is.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = String.class))
    protected String authenticatedSessionUser() {
        return null;
    }

    /** The login of the remember me cookies when they are valid, {@code null} otherwise. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = String.class),
            locals = {@APILocals(name = "cookieLogin", type = String.class),
                    @APILocals(name = "cookieIdentifier", type = String.class),
                    @APILocals(name = "cookieSecret", type = String.class),
                    @APILocals(name = "cookiePrefix", type = String.class),
                    @APILocals(name = "cookies", type = Cookie[].class),
                    @APILocals(name = "cookie", type = Cookie.class),
                    @APILocals(name = "user", type = User.class),
                    @APILocals(name = "loginInfo", type = PersistedLoginInfo.class),
                    @APILocals(name = "e", type = Exception.class)})
    protected String authenticateFromCookie() {
        String cookieLogin = null;
        String cookieIdentifier = null;
        String cookieSecret = null;
        String cookiePrefix = getCookiePrefix();
        Cookie[] cookies = VaadinService.getCurrentRequest().getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if ((cookiePrefix + PERSISTED_LOGIN_COOKIE_LOGIN).equals(cookie.getName())) {
                    cookieLogin = decodeCookieLogin(cookie.getValue());
                }
                if ((cookiePrefix + PERSISTED_LOGIN_COOKIE_IDENTIFIER).equals(cookie.getName())) {
                    cookieIdentifier = cookie.getValue();
                }
                if ((cookiePrefix + PERSISTED_LOGIN_COOKIE_SECRET).equals(cookie.getName())) {
                    cookieSecret = cookie.getValue();
                }
            }
        }
        try {
            if (StringUtils.isAllBlank(cookieLogin, cookieIdentifier, cookieSecret)) {
                // no saved login of this application: nothing to delete
                return null;
            }
            if (!configuration.isAllowPersistentLogin()) {
                // saved logins are switched off: one from before is worth nothing
                deleteRememberMeCookies();
                return null;
            }
            if (StringUtils.isAnyBlank(cookieLogin, cookieIdentifier, cookieSecret)) {
                deleteRememberMeCookies();
                return null;
            }

            // the tabs of a browser come together (after a restart of the server all of them at once) with the same cookie: one after
            // another, so that the first one renews its secret and the others find the renewal (they get in with the secret before it)
            synchronized (cookieLock(cookieLogin)) {
                User user = userService.findByName(cookieLogin);
                PersistedLoginInfo loginInfo = userService.authenticateFromCookie(user, cookieIdentifier, cookieSecret);
                if (loginInfo != null) {
                    if (loginInfo.getPlainSecret() != null) {
                        addRememberMeCookies(user, loginInfo);
                    }
                    return user.getLogin();
                }
                // a saved login that is still there keeps its cookies: deleting them would also delete the ones a request of another
                // tab has just renewed
                if (!isSavedLogin(userService, user, cookieIdentifier)) {
                    deleteRememberMeCookies();
                }
                return null;
            }
        } catch (Exception e) {
            log.error(e.getMessage());
            log.debug(e.getMessage(), e);
            return null;
        }
    }

    /** The lock under which the cookies of one login are checked. */
    private static Object cookieLock(String login) {
        return COOKIE_LOCKS[Math.floorMod(login.toLowerCase(Locale.ROOT).hashCode(), COOKIE_LOCKS.length)];
    }

    /** Whether the user still has the saved login of this identifier (as stored now). */
    private static boolean isSavedLogin(UserService userService, User user, String identifier) throws Exception {
        if (user == null || user.getId() == null) {
            return false;
        }
        User stored = userService.find(user.getId());
        return stored != null && userService.getPersistedLoginInfo(stored).stream()
                .anyMatch(info -> info.getIdentifier().equals(identifier));
    }

    /** Sets the remember me cookies of the user's persisted login. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "user", type = User.class),
                    @APIParameter(name = "persistedLoginInfo", type = PersistedLoginInfo.class)},
            locals = {@APILocals(name = "cookiePrefix", type = String.class),
                    @APILocals(name = "cookieLogin", type = Cookie.class),
                    @APILocals(name = "cookieIdentifier", type = Cookie.class),
                    @APILocals(name = "cookieSecret", type = Cookie.class),
                    @APILocals(name = "cookieSaved", type = Cookie.class),
                    @APILocals(name = "cookie", type = Cookie.class)})
    protected void addRememberMeCookies(User user, PersistedLoginInfo persistedLoginInfo) {
        long ttl = configuration.getPersistentLoginInfoTTL() == null ?
                60 * 60 * 24 * 30 : configuration.getPersistentLoginInfoTTL();
        String cookiePrefix = getCookiePrefix();
        Cookie cookieLogin = new Cookie(cookiePrefix + PERSISTED_LOGIN_COOKIE_LOGIN, encodeCookieLogin(user.getLogin()));
        Cookie cookieIdentifier = new Cookie(cookiePrefix + PERSISTED_LOGIN_COOKIE_IDENTIFIER, persistedLoginInfo.getIdentifier());
        Cookie cookieSecret = new Cookie(cookiePrefix + PERSISTED_LOGIN_COOKIE_SECRET, persistedLoginInfo.getPlainSecret());
        Cookie cookieSaved = new Cookie(cookiePrefix + PERSISTED_LOGIN_COOKIE_WAS_SAVED, "yes");
        for (Cookie cookie : List.of(cookieLogin, cookieIdentifier, cookieSecret, cookieSaved)) {
            cookie.setPath("/");
            cookie.setMaxAge((int) ttl);
            cookie.setSecure(true);
            cookie.setHttpOnly(true);
            cookie.setAttribute("SameSite", "Lax");
            VaadinService.getCurrentResponse().addCookie(cookie);
        }
    }

    /** Deletes the remember me cookies. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "cookiePrefix", type = String.class),
                    @APILocals(name = "cookieLogin", type = Cookie.class),
                    @APILocals(name = "cookieIdentifier", type = Cookie.class),
                    @APILocals(name = "cookieSecret", type = Cookie.class),
                    @APILocals(name = "cookie", type = Cookie.class)})
    protected void deleteRememberMeCookies() {
        String cookiePrefix = getCookiePrefix();
        Cookie cookieLogin = new Cookie(cookiePrefix + PERSISTED_LOGIN_COOKIE_LOGIN, "");
        Cookie cookieIdentifier = new Cookie(cookiePrefix + PERSISTED_LOGIN_COOKIE_IDENTIFIER, "");
        Cookie cookieSecret = new Cookie(cookiePrefix + PERSISTED_LOGIN_COOKIE_SECRET, "");
        for (Cookie cookie : List.of(cookieLogin, cookieIdentifier, cookieSecret)) {
            cookie.setPath("/");
            cookie.setMaxAge(0);
            VaadinService.getCurrentResponse().addCookie(cookie);
        }
    }

    /**
     * Start of the names of the saved login cookies: {@code <namespace>_<context>_<page class>}, only
     * {@code <context>_<page class>} without a namespace.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = String.class),
            locals = {@APILocals(name = "rawContext", type = String.class),
                    @APILocals(name = "context", type = String.class),
                    @APILocals(name = "namespace", type = String.class)})
    private String getCookiePrefix() {
        String rawContext = VaadinRequest.getCurrent().getContextPath();
        String context = (StringUtils.isBlank(rawContext) || "/".equals(rawContext)) ? "root" : rawContext.substring(1);
        String namespace = getCookieNamespace();
        return (StringUtils.isBlank(namespace) ? "" : namespace + "_") + context + "_" + this.getClass().getSimpleName();
    }

    /**
     * The application's name in its cookie names, {@link Configuration#getCookieNamespace()} (the setting
     * {@code cookieNamespace} of the {@code configuration} bean); empty keeps the names without one.
     */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = String.class))
    protected String getCookieNamespace() {
        return configuration.getCookieNamespace();
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "saveLoginCheckBox", type = Checkbox.class),
                    @APILocals(name = "wasSavedCookie", type = String.class)})
    private void login() {
        if (loginOverlay == null) {
            loginOverlay = new PermissiveLoginOverlay();
            loginOverlay.setTitle(getAppTitle());
            loginOverlay.setDescription(getAppDescription());
            loginOverlay.setI18n(getLoginI18n());
            loginOverlay.setForgotPasswordButtonVisible(showForgetPassword());

            Checkbox saveLoginCheckBox = new Checkbox(loc.getValue(L.LABEL_SAVE_LOGIN));
            saveLoginCheckBox.setWidth("100%");
            String wasSavedCookie = getCookiePrefix() + PERSISTED_LOGIN_COOKIE_WAS_SAVED;
            if (VaadinService.getCurrentRequest().getCookies() != null)
                saveLoginCheckBox.setValue(Arrays.stream(VaadinService.getCurrentRequest().getCookies()).anyMatch(cookie ->
                        wasSavedCookie.equals(cookie.getName())));

            // not offered when saved logins are switched off (allowPersistentLogin)
            saveLoginCheckBox.setVisible(configuration.isAllowPersistentLogin());
            loginOverlay.getCustomFormArea().add(saveLoginCheckBox);

            loginOverlay.addLoginListener(event -> {
                String userName = event.getUsername();
                String password = event.getPassword();

                try {
                    boolean authenticated = authenticate(userName, password);

                    if (authenticated) {
                        if (canEnterApp(userName)) {
                            if (configuration.isAllowPersistentLogin() && saveLoginCheckBox.getValue()) {
                                User user = userService.findByName(userName);
                                PersistedLoginInfo persistedLoginInfo = userService.generateNewPersistentInfo(user);
                                addRememberMeCookies(user, persistedLoginInfo);
                                userService.rememberLogin(user, persistedLoginInfo);
                            } else {
                                String cookiePrefix = getCookiePrefix();
                                Cookie cookieSaved = new Cookie(cookiePrefix + PERSISTED_LOGIN_COOKIE_WAS_SAVED, "");
                                cookieSaved.setMaxAge(0);
                                cookieSaved.setPath("/");
                                VaadinService.getCurrentResponse().addCookie(cookieSaved);
                            }
                            loginOverlay.setOpened(false);
                            VaadinService.reinitializeSession(VaadinService.getCurrentRequest());
                            performLogin(userName);
                        } else {
                            loginOverlay.setEnabled(true);
                        }
                    } else {
                        loginOverlay.setError(true);
                        loginOverlay.setEnabled(true);
                    }
                } catch (Exception e) {
                    UIUtils.internalServerError(loc, e);
                }
            });
        }

        loginOverlay.setOpened(true);
    }

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            parameters = {@APIParameter(name = "user", type = String.class)})
    private void performLogin(String user) {
        proceedWithLogin(user);
        // the login set the user's language into the session; a login with the form does not navigate
        PageLanguage.apply(UI.getCurrent(), loc);

        onAttach(new AttachEvent(UI.getCurrent(), false));
    }

    /** Whether the login form shows the forgot password link, false here. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = boolean.class))
    protected boolean showForgetPassword() {
        return false;
    }

    /**
     * The line under the login form, supplied by the application (its name and version, for example
     * {@link BuildInfo#getNamedShortText()}).
     */
    protected abstract String getAppAdditionalInformation();

    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = LoginI18n.class),
            locals = {@APILocals(name = "i18n", type = LoginI18n.class)})
    private LoginI18n getLoginI18n() {
        LoginI18n i18n = LoginI18n.createDefault();

        i18n.setHeader(new LoginI18n.Header());
        i18n.getHeader().setTitle(getAppTitle());
        i18n.getHeader().setDescription(getAppDescription());
        i18n.getForm().setUsername(loc.getValue(L.LABEL_USERNAME));
        i18n.getForm().setPassword(loc.getValue(L.LABEL_PASSWORD));
        i18n.getForm().setTitle(loc.getValue(L.LABEL_LOGIN));
        i18n.getForm().setSubmit(loc.getValue(L.LABEL_LOGIN));

        i18n.getForm().setForgotPassword(loc.getValue(L.LABEL_FORGOT_PASSWORD));
        i18n.setAdditionalInformation(getAppAdditionalInformation());
        i18n.getErrorMessage().setTitle(loc.getValue(L.LABEL_AUTHENTICATION_FAILED));
        i18n.getErrorMessage().setMessage(loc.getValue(L.MSG_AUTHENTICATION_FAILED_INFO));

        return i18n;
    }

    /** Deletes the remember me cookies and logs out. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "prefix", type = String.class),
                    @APILocals(name = "cookieSaved", type = Cookie.class)})
    public void logout() {
        deleteRememberMeCookies();

        String prefix = getCookiePrefix();
        Cookie cookieSaved = new Cookie(prefix + PERSISTED_LOGIN_COOKIE_WAS_SAVED, "");
        cookieSaved.setMaxAge(0);
        cookieSaved.setPath("/");
        VaadinService.getCurrentResponse().addCookie(cookieSaved);

        logoutWithoutCookieClear();
    }

    /** Closes the session and goes to the start page, keeping the remember me cookies. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "currentUi", type = UI.class),
                    @APILocals(name = "rawContext", type = String.class),
                    @APILocals(name = "redirectPath", type = String.class),
                    @APILocals(name = "currentSession", type = VaadinSession.class),
                    @APILocals(name = "wrappedSession", type = WrappedSession.class)})
    public void logoutWithoutCookieClear() {
        UI currentUi = UI.getCurrent();
        if (currentUi != null) {
            String rawContext = VaadinRequest.getCurrent().getContextPath();
            // the root context is "", and the browser goes nowhere for an empty address
            String redirectPath = StringUtils.isBlank(rawContext) ? "/" : rawContext;

            currentUi.getPage().setLocation(redirectPath);
        }

        VaadinSession currentSession = VaadinSession.getCurrent();
        if (currentSession != null) {
            currentSession.close();
        }

        var wrappedSession = VaadinService.getCurrentRequest().getWrappedSession(false);
        if (wrappedSession != null) {
            wrappedSession.invalidate();
        }
    }

    /** Whether the user may enter the application after the login, true here. */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = boolean.class),
            parameters = {@APIParameter(name = "userName", type = String.class)})
    protected boolean canEnterApp(String userName) throws Exception {
        return true;
    }

    /** Closes the session and leaves the application (to an empty page). */
    @PublicAPI(from = "1.0.0",
            returns = @APIReturn(type = void.class),
            locals = {@APILocals(name = "currentUi", type = UI.class),
                    @APILocals(name = "currentSession", type = VaadinSession.class)})
    public void exit() {
        UI currentUi = UI.getCurrent();
        if (currentUi != null) {
            currentUi.getPage().setLocation("about:blank");
        }

        VaadinSession currentSession = VaadinSession.getCurrent();
        if (currentSession != null) {
            currentSession.close();
        }
    }
}