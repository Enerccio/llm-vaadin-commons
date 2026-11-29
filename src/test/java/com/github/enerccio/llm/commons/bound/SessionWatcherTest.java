package com.github.enerccio.llm.commons.bound;

import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.Command;
import com.vaadin.flow.server.VaadinSession;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The watcher on a whole session (its pages, their heartbeats, the grace time), not only the decision: a tab that was closed stops
 * sending heartbeats, its page is closed, and the session ends once the grace time passed without a page; a reload keeps it.
 */
class SessionWatcherTest {

    private static final long HEARTBEAT_TIMEOUT = 5_000;
    private static final long GRACE = SessionManager.DEFAULT_PAGE_GRACE_MILLIS;

    private final AtomicLong now = new AtomicLong(1_000_000);
    private final AtomicBoolean invalidated = new AtomicBoolean();
    private final List<UI> pages = new ArrayList<>();

    private final VaadinSession session = new VaadinSession(null) {
        private final ReentrantLock lock = new ReentrantLock();

        @Override
        public Lock getLockInstance() {
            return lock;
        }

        @Override
        public Collection<UI> getUIs() {
            return List.copyOf(pages);
        }

        @Override
        public void unlock() {
            lock.unlock();
        }
    };

    private final SessionManager manager = new SessionManager() {
        @Override
        long getHeartbeatTimeout(UI ui) {
            return HEARTBEAT_TIMEOUT;
        }
    };

    private SessionInformation sinfo() {
        manager.clock = now::get;
        SessionInformation sinfo = new SessionInformation();
        sinfo.boundVaadinSession = session;
        sinfo.boundSession = (HttpSession) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{HttpSession.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("invalidate")) {
                        invalidated.set(true);
                    }
                    return null;
                });
        return sinfo;
    }

    /** A page of the tab: it sends heartbeats while the tab is open. */
    private UI page() {
        UI page = new UI() {
            private boolean closing;

            @Override
            public VaadinSession getSession() {
                return session;
            }

            @Override
            public boolean isClosing() {
                return closing;
            }

            @Override
            public void close() {
                closing = true;
            }

            @Override
            public void accessSynchronously(Command command) {
                command.execute();
            }
        };
        heartbeat(page);
        pages.add(page);
        return page;
    }

    private void heartbeat(UI page) {
        page.getInternals().setLastHeartbeatTimestamp(now.get());
    }

    @Test
    void aClosedTabEndsTheSessionAfterTheGraceTime() {
        SessionInformation sinfo = sinfo();
        UI tab = page();

        manager.checkSession(sinfo);
        assertThat(tab.isClosing()).isFalse();

        // the tab is closed: no heartbeat any more, the page counts as gone once it missed them for the timeout
        now.addAndGet(HEARTBEAT_TIMEOUT + 1);
        manager.checkSession(sinfo);
        assertThat(tab.isClosing()).as("the page of the closed tab").isTrue();
        assertThat(invalidated).as("the grace time has just begun").isFalse();

        now.addAndGet(GRACE - 1);
        manager.checkSession(sinfo);
        assertThat(invalidated).isFalse();

        now.addAndGet(1);
        manager.checkSession(sinfo);
        assertThat(invalidated).as("no page for the whole grace time").isTrue();
    }

    @Test
    void aReloadWithinTheGraceTimeKeepsTheSession() {
        SessionInformation sinfo = sinfo();
        UI old = page();
        now.addAndGet(HEARTBEAT_TIMEOUT + 1);
        manager.checkSession(sinfo);
        assertThat(old.isClosing()).isTrue();

        // the reload opens the new page a moment later; it sends its heartbeats
        now.addAndGet(GRACE / 2);
        UI reloaded = page();
        manager.checkSession(sinfo);
        for (int i = 0; i < 4; i++) {
            now.addAndGet(GRACE / 2);
            heartbeat(reloaded);
            manager.checkSession(sinfo);
        }
        assertThat(reloaded.isClosing()).isFalse();
        assertThat(invalidated).isFalse();
    }

    @Test
    void aSessionInUseIsNotChecked() throws Exception {
        SessionInformation sinfo = sinfo();
        UI tab = page();
        now.addAndGet(HEARTBEAT_TIMEOUT + GRACE + 1);
        Thread holder = Thread.ofPlatform().start(() -> {
            session.getLockInstance().lock();
            try {
                Thread.sleep(500);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                session.getLockInstance().unlock();
            }
        });
        Thread.sleep(100);
        manager.checkSession(sinfo);
        holder.join();
        assertThat(tab.isClosing()).as("locked by a request: not dead").isFalse();
        assertThat(invalidated).isFalse();
    }
}
