package com.github.enerccio.llm.commons.bound;

import com.github.enerccio.llm.commons.Constants;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.github.enerccio.llm.commons.utils.ThreadUtils;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.WrappedHttpSession;
import com.vaadin.flow.server.WrappedSession;
import jakarta.servlet.http.HttpSession;
import com.github.enerccio.llm.commons.domain.service.run.Runs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.InitializingBean;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Tracks every HTTP session of the application (fed by {@link SessionTrackingListener}), binds the logged-in user
 * to it and closes UIs (and with them the session) that stopped sending heartbeats.
 */
public class SessionManager extends Thread implements InitializingBean, DisposableBean {
    private static final Logger log = LoggerFactory.getLogger(SessionManager.class);
    private static final Predicate<User> MATCH_ALL = (user) -> true;
    private static final Predicate<SessionInformation> FILTER_NO_USERS = (sinfo) -> sinfo.boundUser != null;
    private static final ThreadLocal<VaadinSession> ACTIVE_SESSION = new ThreadLocal<>();

    private final ConcurrentHashMap<String, SessionInformation> activeSessions = new ConcurrentHashMap<>();
    private long timeout = 1000L * Constants.DEAD_SESSION_CHECK_TIMEOUT;
    /**
     * How long a session may be without a live page before it is ended. A reload closes the page first and opens the
     * new one with the next request, so for a moment the session has none; without the wait a check in that moment
     * would log the user out.
     */
    static final long DEFAULT_PAGE_GRACE_MILLIS = 30_000L;
    private volatile long pageGrace = DEFAULT_PAGE_GRACE_MILLIS;

    // the clock of the watcher, for tests
    volatile java.util.function.LongSupplier clock = System::currentTimeMillis;

    /** The session watcher, a daemon thread started with the bean. */
    public SessionManager() {
        setDaemon(true);
        setName("Inactive session watcher");
    }

    /** Starts tracking a new session of the container. */
    public void onSessionCreate(HttpSession session) {
        activeSessions.computeIfAbsent(session.getId(), _ -> {
            SessionInformation sinfo = new SessionInformation();
            sinfo.boundSession = session;
            return sinfo;
        });
    }

    /** Stops tracking a session that was destroyed and tells its close listeners. */
    public void onSessionDestroy(HttpSession session) {
        SessionInformation sessionInformation = activeSessions.remove(session.getId());
        if (sessionInformation == null)
            return;
        // the generations its pages started end with it; agents and jobs of the user keep going
        if (sessionInformation.boundVaadinSession != null) {
            try {
                Runs.stopGenerationsOf(sessionInformation.boundVaadinSession);
            } catch (RuntimeException e) {
                log.warn("The generations of an ended session could not be stopped: {}", e.getMessage());
            }
        }

        for (SessionInformation otherSession : new ArrayList<>(activeSessions.values())) {
            VaadinSession otherVaadinSession = otherSession.boundVaadinSession;
            if (otherVaadinSession == null)
                continue;

            for (SessionCloseListener listener : new ArrayList<>(otherSession.sessionCloseListeners)) {
                try {
                    // access() may run the command later and on another thread, so the request scope is set inside
                    otherVaadinSession.access(() -> {
                        try (InRequestScope _ = new InRequestScope(otherSession.accessAttributes)) {
                            listener.onSessionClose(sessionInformation);
                        }
                    });
                } catch (Throwable e) {
                    log.error(e.getMessage());
                    log.debug(e.getMessage(), e);
                }
            }
        }
    }

    /** Binds the session to the user who logged in on it (and to its Vaadin session and request context). */
    public void userLoggedIn(User user, VaadinSession session) {
        WrappedSession wrappedSession = session.getSession();
        String sessionId = wrappedSession.getId();
        SessionInformation sinfo = activeSessions.get(sessionId);

        if (sinfo == null && wrappedSession instanceof WrappedHttpSession whs) {
            // session was created before the listener was registered, track it now
            log.warn("Missing session information for user {}, sessionId={}, registering", user.getLogin(), sessionId);
            onSessionCreate(whs.getHttpSession());
            sinfo = activeSessions.get(sessionId);
        }

        if (sinfo == null) {
            log.error("MISSING SESSION INFORMATION FOR USER {}, sessionId={}", user.getLogin(), sessionId);
            return;
        }

        for (UI ui : session.getUIs())
            ui.getInternals().setLastHeartbeatTimestamp(System.currentTimeMillis());

        synchronized (sinfo) {
            if (!sinfo.initialized) {
                sinfo.mainUi = UI.getCurrent();
                sinfo.boundVaadinSession = session;
                sinfo.accessAttributes = ThreadCopyRequestAttributes.create();
                sinfo.boundSession.setAttribute("userName", user.getLogin());
                // the session scoped proxy can't be used outside of its session, and boundUser is read by other threads
                User snapshot = new User();
                snapshot.setId(user.getId());
                snapshot.setLogin(user.getLogin());
                snapshot.setFullName(user.getFullName());
                snapshot.setAdmin(user.isAdmin());
                sinfo.boundUser = snapshot;
                sinfo.initialized = true;
            }
        }
    }

    /** The open sessions of the user. */
    public List<SessionInformation> getOpenedSessions(User user) {
        List<SessionInformation> sessionInformations = new ArrayList<>();
        for (SessionInformation sessionInformation : activeSessions.values()) {
            User boundUser = sessionInformation.boundUser;
            if (boundUser != null && boundUser.getId().equals(user.getId())) {
                sessionInformations.add(sessionInformation);
            }
        }
        return sessionInformations;
    }

    /** Adds a listener that is told when the current session closes. */
    public void addSessionCloseListener(SessionCloseListener listener) {
        String sessionId = VaadinSession.getCurrent().getSession().getId();
        SessionInformation sinfo = activeSessions.get(sessionId);

        if (sinfo != null) {
            sinfo.sessionCloseListeners.add(listener);
        }
    }

    @Override
    public void run() {
        while (!isInterrupted()) {
            try {
                //noinspection BusyWait
                Thread.sleep(Math.max(1000L, timeout / 10));
            } catch (InterruptedException e) {
                return;
            }

            for (SessionInformation sinfo : activeSessions.values()) {
                try {
                    checkSession(sinfo);
                } catch (Throwable e) {
                    // never let a single broken session kill the watcher
                    log.error(e.getMessage());
                    log.debug(e.getMessage(), e);
                }
            }
        }
    }

    /** Sets how long a session may be without a live page before it is ended, in milliseconds (0: ended at once). */
    public void setPageGrace(long pageGrace) {
        this.pageGrace = Math.max(0, pageGrace);
    }

    /**
     * Whether a session is to be ended now; keeps the time it was first seen without a live page in
     * {@link SessionInformation#withoutPageSince}.
     */
    static boolean isDueToEnd(SessionInformation sinfo, boolean hasLivePage, long now, long grace) {
        if (hasLivePage) {
            sinfo.withoutPageSince = 0;
            return false;
        }
        long since = sinfo.withoutPageSince;
        if (since == 0) {
            sinfo.withoutPageSince = since = now;
        }
        return now - since >= grace;
    }

    /**
     * UI detach detection based on session; once every UI of the session is closed and stays closed for the grace
     * time, the session is invalidated.
     */
    void checkSession(SessionInformation sinfo) {
        VaadinSession session = sinfo.boundVaadinSession;
        if (session == null)
            return;

        Lock lock = session.getLockInstance();
        // a session that is locked right now is being used by someone, so it is not dead
        if (lock == null || !lock.tryLock())
            return;

        boolean invalidate = false;
        try {
            for (UI ui : new ArrayList<>(session.getUIs())) {
                if (!isUIActive(ui, lock)) {
                    ui.accessSynchronously(ui::close);
                }
            }

            boolean hasLivePage = !session.getUIs().stream().allMatch(UI::isClosing);
            invalidate = isDueToEnd(sinfo, hasLivePage, clock.getAsLong(), pageGrace);
        } finally {
            session.unlock();
        }

        if (invalidate) {
            try (InRequestScope _ = new InRequestScope(sinfo.accessAttributes)) {
                sinfo.boundSession.invalidate();
            } catch (IllegalStateException e) {
                // already invalidated, but the destroy event did not reach us
                activeSessions.values().remove(sinfo);
            }
        }
    }

    private boolean isUIActive(UI ui, Lock sessionLock) {
        if (ui.isClosing()) {
            return false;
        }

        // somebody (request thread or background task) is waiting for the session, it is alive
        if (sessionLock instanceof ReentrantLock rl && rl.hasQueuedThreads()) {
            ui.getInternals().setLastHeartbeatTimestamp(clock.getAsLong());
            return true;
        }

        long timeout = getHeartbeatTimeout(ui);
        return timeout < 0 || clock.getAsLong() - ui.getInternals().getLastHeartbeatTimestamp() < timeout;
    }

    /**
     * Heartbeat timeout for the UI, never shorter than three heartbeat intervals, otherwise idle (but open) UIs
     * would be closed between two heartbeats.
     */
    long getHeartbeatTimeout(UI ui) {
        long timeout = getHeartbeatTimeout();
        if (timeout < 0)
            return timeout;
        int heartbeatInterval = ui.getSession().getConfiguration().getHeartbeatInterval();
        if (heartbeatInterval > 0)
            timeout = Math.max(timeout, 3L * 1000 * heartbeatInterval);
        return timeout;
    }

    /** How long a page may miss its heartbeat before its session counts as gone, in milliseconds. */
    public long getHeartbeatTimeout() {
        return timeout;
    }

    /** The users who have an open session. */
    public List<User> getActiveUsers() {
        return activeSessions.values().stream().filter(FILTER_NO_USERS).map(sinfo -> sinfo.boundUser).collect(Collectors.toList());
    }

    /**
     * Runs the work for every session of a logged-in user, see {@link #runForUsers(java.util.function.Predicate, RunInSession, boolean)}.
     */
    public void runForUsers(RunInSession runnable, boolean uiBound) {
        runForUsers(MATCH_ALL, runnable, uiBound);
    }

    /**
     * Runs the runnable for every session of a logged-in user matching the test. When uiBound, the runnable is
     * executed asynchronously with the session (and one of its UIs) locked.
     */
    public void runForUsers(Predicate<User> test, RunInSession runnable, boolean uiBound) {
        runForUsers(test, runnable, uiBound, false);
    }

    /**
     * As {@link #runForUsers(Predicate, RunInSession, boolean)}, with skipCurrent the caller's own session is left out.
     */
    public void runForUsers(Predicate<User> test, RunInSession runnable, boolean uiBound, boolean skipCurrent) {
        Predicate<SessionInformation> sessionInfoTest = (sinfo) -> test.test(sinfo.boundUser);
        VaadinSession vaadinSession = VaadinSession.getCurrent();
        ThreadUtils.executeInThread(() -> {
            activeSessions.values().parallelStream().filter(FILTER_NO_USERS).filter(sessionInfoTest).forEach(sinfo -> {
                try {
                    // no Vaadin session outside the UI thread, then there is nothing to skip
                    if (skipCurrent && vaadinSession != null && vaadinSession == sinfo.boundVaadinSession)
                        return;
                    if (uiBound) {
                        sinfo.boundVaadinSession.access(() -> {
                            try (InRequestScope _ = new InRequestScope(sinfo.accessAttributes)) {
                                UI ui = getLiveUI(sinfo);
                                if (ui != null) {
                                    ui.access(() -> {
                                        try (InRequestScope _ = new InRequestScope(sinfo.accessAttributes)) {
                                            runnable.run(sinfo);
                                        }
                                    });
                                } else {
                                    runnable.run(sinfo);
                                }
                            }
                        });
                    } else {
                        try (InRequestScope _ = new InRequestScope(sinfo.accessAttributes)) {
                            runnable.run(sinfo);
                        }
                    }
                } catch (Throwable e) {
                    log.error(e.getMessage());
                    log.debug(e.getMessage(), e);
                }
            });
        });
    }

    /**
     * Reloads the page of every open session of the user, so what depends on what they are allowed to do (permissions)
     * is built again. Asynchronous; the caller's own session is left out.
     */
    public void reloadUser(User user) {
        runForUsers(u -> user.getId().equals(u.getId()), sinfo -> {
            UI ui = getLiveUI(sinfo);
            if (ui != null) {
                ui.getPage().reload();
            }
        }, true, true);
    }

    /**
     * Main UI of the session if still alive, otherwise any other alive UI of the session.
     */
    private UI getLiveUI(SessionInformation sinfo) {
        UI mainUi = sinfo.mainUi;
        if (mainUi != null && !mainUi.isClosing() && mainUi.getSession() == sinfo.boundVaadinSession)
            return mainUi;
        for (UI ui : sinfo.boundVaadinSession.getUIs()) {
            if (!ui.isClosing())
                return ui;
        }
        return null;
    }

    /** What is known of the session with this id, {@code null} for an unknown one. */
    public SessionInformation getSessionInformation(String sessionId) {
        return activeSessions.get(sessionId);
    }

    /** The ids of the sessions being tracked. */
    public Set<String> getActiveSessionIds() {
        return Collections.unmodifiableSet(activeSessions.keySet());
    }

    @Override
    public void destroy() throws Exception {
        interrupt();
        join(timeout);
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        start();
    }

    /** How long a page may miss its heartbeat, in milliseconds; the same as {@link #getHeartbeatTimeout()}. */
    public long getTimeout() {
        return timeout;
    }

    /** Sets how long a page may miss its heartbeat, in milliseconds. */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    /** Whether the current thread works for the Vaadin session it entered with {@link #onSessionEnter()}. */
    public static boolean isLocalCall() {
        return VaadinSession.getCurrent() == ACTIVE_SESSION.get();
    }

    /** Marks the current thread as working for the current Vaadin session. */
    public static void onSessionEnter() {
        ACTIVE_SESSION.set(VaadinSession.getCurrent());
    }

    /** Clears the mark of {@link #onSessionEnter()}. */
    public static void onSessionExit() {
        ACTIVE_SESSION.remove();
    }
}
