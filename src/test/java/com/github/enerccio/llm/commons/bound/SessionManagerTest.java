package com.github.enerccio.llm.commons.bound;

import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.Command;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.WrappedHttpSession;
import com.vaadin.flow.server.WrappedSession;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The sessions of the users ({@link SessionManager}): a login binds the session to the user, the open sessions and the
 * active users are known, work runs in the sessions of chosen users, the close of a session is told to the others, and a
 * password change or a rename ends the other sessions of the user ({@code UserServiceImpl.endSessions}) but not the
 * caller's own.
 * <p>
 * The sessions are fakes: an HTTP session that records {@code invalidate} and a Vaadin session that runs {@code access} at
 * once, without a running Vaadin service.
 */
class SessionManagerTest extends PlatformTestBase {

    @Autowired
    private SessionManager sessionManager;

    private final List<Tab> tabs = new ArrayList<>();

    /** A browser of the test: its HTTP session and Vaadin session. */
    private static final class Tab {
        final String id = UUID.randomUUID().toString();
        final AtomicBoolean invalidated = new AtomicBoolean();
        final Map<String, Object> attributes = new ConcurrentHashMap<>();
        final HttpSession http = (HttpSession) Proxy.newProxyInstance(Tab.class.getClassLoader(), new Class<?>[]{HttpSession.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getId" -> id;
                    case "invalidate" -> {
                        invalidated.set(true);
                        yield null;
                    }
                    case "setAttribute" -> {
                        attributes.put((String) args[0], args[1]);
                        yield null;
                    }
                    case "getAttribute" -> attributes.get((String) args[0]);
                    case "hashCode" -> id.hashCode();
                    case "equals" -> proxy == args[0];
                    case "toString" -> "session " + id;
                    default -> null;
                });
        final VaadinSession vaadin = new VaadinSession(null) {
            private final ReentrantLock lock = new ReentrantLock();
            private final WrappedSession wrapped = new WrappedHttpSession(http);

            @Override
            public WrappedSession getSession() {
                return wrapped;
            }

            @Override
            public Lock getLockInstance() {
                return lock;
            }

            @Override
            public Collection<UI> getUIs() {
                return List.of();
            }

            @Override
            public Future<Void> access(Command command) {
                command.execute();
                return CompletableFuture.completedFuture(null);
            }
        };
    }

    private Tab open(User user) {
        Tab tab = new Tab();
        tabs.add(tab);
        sessionManager.onSessionCreate(tab.http);
        sessionManager.userLoggedIn(user, tab.vaadin);
        return tab;
    }

    @AfterEach
    void close() {
        VaadinSession.setCurrent(null);
        for (Tab tab : tabs) {
            sessionManager.onSessionDestroy(tab.http);
        }
    }

    private static void await(AtomicBoolean flag) throws InterruptedException {
        for (int i = 0; i < 100 && !flag.get(); i++) {
            Thread.sleep(20);
        }
    }

    @Test
    void aLoginBindsTheSessionToTheUser() throws Exception {
        User user = login();
        Tab tab = open(user);

        assertThat(sessionManager.getOpenedSessions(user)).hasSize(1);
        SessionInformation info = sessionManager.getSessionInformation(tab.id);
        assertThat(info.getUser().getLogin()).isEqualTo(user.getLogin());
        assertThat(info.getVaadinSession()).isSameAs(tab.vaadin);
        assertThat(info.getHttpSession()).isSameAs(tab.http);
        assertThat(tab.attributes).containsEntry("userName", user.getLogin());
        assertThat(sessionManager.getActiveUsers()).extracting(User::getId).contains(user.getId());
        assertThat(sessionManager.getActiveSessionIds()).contains(tab.id);
    }

    @Test
    void aSecondLoginOnTheSameSessionKeepsTheFirstUser() throws Exception {
        User first = login();
        Tab tab = open(first);
        User second = createUser();

        sessionManager.userLoggedIn(second, tab.vaadin);

        assertThat(sessionManager.getSessionInformation(tab.id).getUser().getId()).isEqualTo(first.getId());
        assertThat(sessionManager.getOpenedSessions(second)).isEmpty();
    }

    @Test
    void workRunsInTheSessionsOfTheChosenUsers() throws Exception {
        User alice = login();
        User bob = createUser();
        open(alice);
        open(alice);
        open(bob);
        List<String> ran = new CopyOnWriteArrayList<>();
        CountDownLatch done = new CountDownLatch(2);

        sessionManager.runForUsers(u -> u.getId().equals(alice.getId()), info -> {
            ran.add(info.getUser().getLogin());
            done.countDown();
        }, false);

        assertThat(done.await(5, TimeUnit.SECONDS)).isTrue();
        Thread.sleep(100);
        assertThat(ran).containsExactly(alice.getLogin(), alice.getLogin());
    }

    @Test
    void theOtherSessionsHearThatOneClosed() throws Exception {
        User user = login();
        Tab listening = open(user);
        Tab closing = open(createUser());
        List<String> closed = new CopyOnWriteArrayList<>();
        VaadinSession.setCurrent(listening.vaadin);
        sessionManager.addSessionCloseListener(info -> closed.add(info.getHttpSession().getId()));

        sessionManager.onSessionDestroy(closing.http);

        assertThat(closed).containsExactly(closing.id);
        assertThat(sessionManager.getSessionInformation(closing.id)).isNull();
    }

    @Test
    void aPasswordChangeEndsTheOtherSessionsOfTheUser() throws Exception {
        User user = login();
        Tab own = open(user);
        Tab other = open(user);
        Tab someoneElse = open(createUser());
        VaadinSession.setCurrent(own.vaadin);

        userService.changePassword(userService.find(user.getId()), "a new password 123");

        await(other.invalidated);
        assertThat(other.invalidated).as("the other session of the user").isTrue();
        Thread.sleep(100);
        assertThat(own.invalidated).as("the caller's own").isFalse();
        assertThat(someoneElse.invalidated).as("another user's").isFalse();
    }

    @Test
    void aRenameEndsTheOtherSessionsOfTheUser() throws Exception {
        User user = loginAdmin();
        User renamed = createUser();
        Tab tab = open(renamed);

        User stored = userService.find(renamed.getId());
        stored.setLogin(uniqueName("renamed"));
        userService.save(stored);

        await(tab.invalidated);
        assertThat(tab.invalidated).isTrue();
    }
}
