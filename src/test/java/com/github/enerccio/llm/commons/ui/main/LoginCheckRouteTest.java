package com.github.enerccio.llm.commons.ui.main;

import com.github.enerccio.llm.commons.loc.Localization;
import java.util.Locale;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.Language;
import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.Configuration;
import com.github.enerccio.llm.commons.domain.security.PersistedLoginInfo;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.github.enerccio.llm.commons.ui.dialogs.UserDialog;
import com.github.mvysny.fakeservlet.FakeRequest;
import com.github.mvysny.fakeservlet.FakeResponse;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.checkbox.Checkbox;
import com.vaadin.flow.component.login.AbstractLogin;
import com.vaadin.flow.component.login.LoginOverlay;
import com.vaadin.flow.component.page.Page;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinServletResponse;
import com.github.mvysny.kaributesting.v10.Routes;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.router.Route;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.ServletResponseWrapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;

import static com.github.mvysny.kaributesting.v10.LocatorJ._find;
import static com.github.mvysny.kaributesting.v10.LocatorJ._get;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link LoginCheckRoute} on the server (Karibu, its fake request and response): the login form, a wrong password, a login that
 * enters the application, the remember me cookies a saved login sets and the next visit logs in with, cookies that are not
 * valid are deleted, and the logout deletes them.
 */
class LoginCheckRouteTest extends PlatformUITestBase {

    @Autowired
    private Configuration configuration;

    @Autowired
    private SessionPoint sessionPoint;

    @Autowired
    private Localization loc;

    private boolean allowPersistentLogin;

    /** An entry page of a test application. */
    static final class Entry extends LoginCheckRoute {
        final List<String> entered = new ArrayList<>();

        @Override
        protected String getAppTitle() {
            return "Test application";
        }

        @Override
        protected String getAppDescription() {
            return "For the tests";
        }

        @Override
        protected boolean authenticate(String userName, String password) throws Exception {
            return userService.authenticate(userName, password, clientAddress());
        }

        @Override
        protected void proceedWithLogin(String username) {
            entered.add(username);
        }

        @Override
        protected String getAppAdditionalInformation() {
            return "version 0";
        }

        void show() {
            showLogin();
        }
    }

    @BeforeEach
    void savedLogins() {
        allowPersistentLogin = configuration.isAllowPersistentLogin();
        configuration.setAllowPersistentLogin(true);
    }

    @AfterEach
    void restore() {
        configuration.setAllowPersistentLogin(allowPersistentLogin);
    }

    /** The start page the logout goes to. */
    @Route("")
    public static final class Start extends Div {
    }

    @Override
    protected Routes routes() {
        Routes routes = super.routes();
        routes.getRoutes().add(Start.class);
        return routes;
    }

    private static FakeRequest request() {
        ServletRequest request = VaadinServletRequest.getCurrent().getHttpServletRequest();
        while (request instanceof ServletRequestWrapper wrapper) {
            request = wrapper.getRequest();
        }
        return (FakeRequest) request;
    }

    private static FakeResponse response() {
        ServletResponse response = VaadinServletResponse.getCurrent().getHttpServletResponse();
        while (response instanceof ServletResponseWrapper wrapper) {
            response = wrapper.getResponse();
        }
        return (FakeResponse) response;
    }

    private static List<Cookie> setCookies(String part) {
        return response().getCookies().stream().filter(c -> c.getName().contains(part)).toList();
    }

    private Entry entry() {
        Entry entry = new Entry();
        UI.getCurrent().add(entry);
        entry.show();
        return entry;
    }

    private static void login(String user, String password) {
        LoginOverlay overlay = _get(LoginOverlay.class);
        ComponentUtil.fireEvent(overlay, new AbstractLogin.LoginEvent(overlay, true, user, password));
    }

    @Test
    void theLocksOfTheCookieCheckAreAFixedNumber() throws Exception {
        java.lang.reflect.Method cookieLock = LoginCheckRoute.class.getDeclaredMethod("cookieLock", String.class);
        cookieLock.setAccessible(true);
        java.util.Set<Object> locks = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        for (int i = 0; i < 5000; i++) {
            locks.add(cookieLock.invoke(null, "login-" + i));
        }
        assertThat(locks).hasSizeBetween(2, 64);
        assertThat(cookieLock.invoke(null, "Anna")).isSameAs(cookieLock.invoke(null, "anna"));
    }

    @Test
    void theFormShowsAndAWrongPasswordIsAnError() throws Exception {
        User user = createUser();
        Entry entry = entry();

        LoginOverlay overlay = _get(LoginOverlay.class);
        assertThat(overlay.isOpened()).isTrue();

        login(user.getLogin(), "not the password");

        assertThat(overlay.isError()).isTrue();
        assertThat(entry.entered).isEmpty();
    }

    @Test
    void theLoginPageIsInTheBrowsersLanguage() throws Exception {
        createUser();
        sessionPoint.setLanguage(null);
        request().setLocaleInt(Locale.forLanguageTag("de-AT"));

        entry();

        Language german = Language.of("de");
        assertThat(sessionPoint.getLanguage()).isEqualTo(german);
        assertThat(_find(Checkbox.class)).extracting(Checkbox::getLabel).contains(loc.getValue(german, L.LABEL_SAVE_LOGIN));
        assertThat(loc.getValue(german, L.LABEL_SAVE_LOGIN)).isNotEqualTo(loc.getValue(Language.EN, L.LABEL_SAVE_LOGIN));
    }

    @Test
    void aSessionWithALanguageKeepsItOnTheLoginPage() throws Exception {
        createUser();
        sessionPoint.setLanguage(Language.of("ja"));
        request().setLocaleInt(Locale.GERMANY);

        entry();

        assertThat(sessionPoint.getLanguage()).isEqualTo(Language.of("ja"));
    }

    @Test
    void theRightPasswordEntersWithoutASavedLogin() throws Exception {
        User user = createUser();
        Entry entry = entry();

        login(user.getLogin(), DEFAULT_PASSWORD);

        assertThat(entry.entered).containsExactly(user.getLogin());
        assertThat(_get(LoginOverlay.class).isOpened()).isFalse();
        assertThat(setCookies("rememberMe_secret")).isEmpty();
        assertThat(userService.getPersistedLoginInfo(userService.find(user.getId()))).isEmpty();
    }

    @Test
    void aSavedLoginSetsTheCookiesAndTheNextVisitLogsInWithThem() throws Exception {
        User user = createUser();
        entry();
        Checkbox save = _find(Checkbox.class).stream().filter(c -> c.getLabel() != null).findFirst().orElseThrow();
        save.setValue(true);

        login(user.getLogin(), DEFAULT_PASSWORD);

        List<Cookie> cookies = response().getCookies().stream().filter(c -> c.getName().contains("rememberMe")).toList();
        assertThat(cookies).extracting(Cookie::getName).anyMatch(n -> n.endsWith("rememberMe_login"))
                .anyMatch(n -> n.endsWith("rememberMe_secret"));
        assertThat(cookies).allMatch(Cookie::isHttpOnly).allMatch(Cookie::getSecure);
        assertThat(userService.getPersistedLoginInfo(userService.find(user.getId()))).hasSize(1);

        // the next visit brings the cookies along
        for (Cookie cookie : cookies) {
            request().addCookie(new Cookie(cookie.getName(), cookie.getValue()));
        }
        response().getCookies().clear();
        UI.getCurrent().removeAll();
        Entry next = entry();

        assertThat(next.entered).containsExactly(user.getLogin());
    }

    @Test
    void cookiesThatAreNotValidAreDeleted() throws Exception {
        User user = createUser();
        Entry probe = new Entry();
        UI.getCurrent().add(probe);
        String prefix = "root_" + Entry.class.getSimpleName();
        String namespace = configuration.getCookieNamespace();
        if (namespace != null && !namespace.isBlank()) {
            prefix = namespace + "_" + prefix;
        }
        request().addCookie(new Cookie(prefix + LoginCheckRoute.PERSISTED_LOGIN_COOKIE_LOGIN, user.getLogin()));
        request().addCookie(new Cookie(prefix + LoginCheckRoute.PERSISTED_LOGIN_COOKIE_IDENTIFIER, "made up"));
        request().addCookie(new Cookie(prefix + LoginCheckRoute.PERSISTED_LOGIN_COOKIE_SECRET, "made up"));

        probe.show();

        assertThat(probe.entered).isEmpty();
        assertThat(_get(LoginOverlay.class).isOpened()).isTrue();
        assertThat(setCookies("rememberMe_secret")).singleElement().satisfies(c -> assertThat(c.getMaxAge()).isZero());
    }

    @Test
    void aCookieWhoseSecretWasRenewedMeanwhileKeepsTheCookies() throws Exception {
        User user = userService.find(createUser().getId());
        PersistedLoginInfo info = userService.generateNewPersistentInfo(user);
        userService.addPersistedLoginInfo(user, info);
        userService.save(user);
        // renewed twice by other requests: the secret of this cookie is no longer accepted, the saved login is still there
        PersistedLoginInfo second = userService.authenticateFromCookie(userService.find(user.getId()), info.getIdentifier(), info.getPlainSecret());
        userService.authenticateFromCookie(userService.find(user.getId()), second.getIdentifier(), second.getPlainSecret());

        Entry probe = new Entry();
        UI.getCurrent().add(probe);
        String prefix = "root_" + Entry.class.getSimpleName();
        String namespace = configuration.getCookieNamespace();
        if (namespace != null && !namespace.isBlank()) {
            prefix = namespace + "_" + prefix;
        }
        request().addCookie(new Cookie(prefix + LoginCheckRoute.PERSISTED_LOGIN_COOKIE_LOGIN, user.getLogin()));
        request().addCookie(new Cookie(prefix + LoginCheckRoute.PERSISTED_LOGIN_COOKIE_IDENTIFIER, info.getIdentifier()));
        request().addCookie(new Cookie(prefix + LoginCheckRoute.PERSISTED_LOGIN_COOKIE_SECRET, info.getPlainSecret()));

        probe.show();

        assertThat(probe.entered).isEmpty();
        // the browser may already hold the renewed cookies: they are not deleted
        assertThat(setCookies("rememberMe_secret")).isEmpty();
    }

    @Test
    void aLateRequestWithTheSecretBeforeTheRenewalGetsInAndLeavesTheCookies() throws Exception {
        User user = userService.find(createUser().getId());
        PersistedLoginInfo info = userService.generateNewPersistentInfo(user);
        userService.addPersistedLoginInfo(user, info);
        userService.save(user);
        // another tab renewed it a moment ago
        userService.authenticateFromCookie(userService.find(user.getId()), info.getIdentifier(), info.getPlainSecret());

        Entry probe = new Entry();
        UI.getCurrent().add(probe);
        String prefix = "root_" + Entry.class.getSimpleName();
        String namespace = configuration.getCookieNamespace();
        if (namespace != null && !namespace.isBlank()) {
            prefix = namespace + "_" + prefix;
        }
        request().addCookie(new Cookie(prefix + LoginCheckRoute.PERSISTED_LOGIN_COOKIE_LOGIN, user.getLogin()));
        request().addCookie(new Cookie(prefix + LoginCheckRoute.PERSISTED_LOGIN_COOKIE_IDENTIFIER, info.getIdentifier()));
        request().addCookie(new Cookie(prefix + LoginCheckRoute.PERSISTED_LOGIN_COOKIE_SECRET, info.getPlainSecret()));

        probe.show();

        assertThat(probe.entered).containsExactly(user.getLogin());
        assertThat(setCookies("rememberMe_secret")).isEmpty();
    }

    @Test
    void withoutUsersTheFirstUserIsCreated() throws Exception {
        if (userService.existsUsers()) {
            // the database of the fork is shared: the first user's form only shows in an empty one
            assertThat(_find(UserDialog.class)).isEmpty();
            return;
        }
        entry();
        assertThat(_get(UserDialog.class).isFirstTime()).isTrue();
    }

    @Test
    void theLogoutDeletesTheCookies() throws Exception {
        login();
        Entry entry = new Entry();
        UI.getCurrent().add(entry);

        // the logout goes to the start page, which is a new request: the cookies are in the response of this one
        FakeResponse response = response();

        entry.logout();

        assertThat(response.getCookies()).filteredOn(c -> c.getName().contains("rememberMe")).isNotEmpty()
                .allMatch(c -> c.getMaxAge() == 0);
    }

    /** An empty address is no address: the browser would stay on the page of the ended session. */
    @Test
    void theLogoutAtTheRootContextGoesToTheStartPage() throws Exception {
        login();
        assertThat(VaadinServletRequest.getCurrent().getContextPath()).isEmpty();
        List<String> locations = new ArrayList<>();
        UI ui = new UI() {
            private final Page page = new Page(this) {
                @Override
                public void setLocation(String uri) {
                    locations.add(uri);
                }
            };

            @Override
            public Page getPage() {
                return page;
            }
        };
        UI.setCurrent(ui);

        new Entry().logout();

        assertThat(locations).containsExactly("/");
    }
}
