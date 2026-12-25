package com.github.enerccio.llm.commons.bound;

import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.WrappedHttpSession;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionBindingEvent;
import jakarta.servlet.http.HttpSessionBindingListener;
import org.springframework.beans.factory.ObjectFactory;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.context.request.SessionScope;
import org.springframework.web.util.WebUtils;

import java.io.Serializable;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The {@code session} scope of Spring that also works on a thread without a request that holds a Vaadin session: a task of
 * {@code ui.access} that a worker thread runs (Vaadin runs the queued tasks of a session on the thread that unlocks it, a thread
 * of a model or a timer). There the session scoped beans ({@code user}, {@code sessionPoint}) are those of the HTTP session of
 * the Vaadin session the thread holds, the session of the page the task is for.
 * <p>
 * The same goes for a thread whose request context (a request, or a {@link ThreadCopyRequestAttributes}) is of another browser session than the
 * Vaadin session it holds: a task for the page of one user that the request of another user runs has the beans of the page's user. A request
 * context of the held session itself is used as it is, and so is a {@link DetachedRequestAttributes}, which is made current on purpose to work as
 * its user whatever page is held: a task that such work gives to a page of another user has to clear the context itself.
 * <p>
 * Declare it as a bean in the application's Spring XML; it replaces the {@code session} scope of the web context:
 * {@code <bean class="com.github.enerccio.llm.commons.bound.VaadinSessionScope" />}.
 */
public class VaadinSessionScope extends SessionScope implements BeanFactoryPostProcessor {

    private final Supplier<VaadinSession> currentSession;

    /** The scope of the Vaadin session current on the thread. */
    public VaadinSessionScope() {
        this(VaadinSession::getCurrent);
    }

    /** For tests: the Vaadin session the thread holds. */
    VaadinSessionScope(Supplier<VaadinSession> currentSession) {
        this.currentSession = currentSession;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        beanFactory.registerScope(WebApplicationContext.SCOPE_SESSION, this);
    }

    @Override
    public Object get(String name, ObjectFactory<?> objectFactory) {
        try (ThreadCopyRequestAttributes.InRequestScope _ = fallback()) {
            return super.get(name, objectFactory);
        }
    }

    @Override
    public Object remove(String name) {
        try (ThreadCopyRequestAttributes.InRequestScope _ = fallback()) {
            return super.remove(name);
        }
    }

    @Override
    public void registerDestructionCallback(String name, Runnable callback) {
        try (ThreadCopyRequestAttributes.InRequestScope _ = fallback()) {
            super.registerDestructionCallback(name, callback);
        }
    }

    @Override
    public String getConversationId() {
        try (ThreadCopyRequestAttributes.InRequestScope _ = fallback()) {
            return super.getConversationId();
        }
    }

    /** The context of the held Vaadin session's HTTP session while there is no request context or one of another session, else nothing. */
    private ThreadCopyRequestAttributes.InRequestScope fallback() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        VaadinSession session = request instanceof DetachedRequestAttributes ? null : currentSession.get();
        if (session == null || !session.hasLock() || !(session.getSession() instanceof WrappedHttpSession wrapped)
                || request != null && !ofAnother(request, wrapped.getHttpSession())) {
            return new ThreadCopyRequestAttributes.InRequestScope(null);
        }
        return new ThreadCopyRequestAttributes.InRequestScope(new HttpSessionAttributes(wrapped.getHttpSession()));
    }

    private static boolean ofAnother(RequestAttributes request, HttpSession held) {
        if (request instanceof HttpSessionAttributes) {
            return false; // of a lookup that goes on
        }
        try {
            return !held.getId().equals(request.getSessionId());
        } catch (IllegalStateException e) {
            return true; // the request is over, and it had no session
        }
    }

    /**
     * A request context of an HTTP session alone: the session scope is the session's attributes, the request scope is kept for
     * the length of one lookup.
     */
    static final class HttpSessionAttributes implements RequestAttributes {

        private final HttpSession session;
        private final Map<String, Object> request = new ConcurrentHashMap<>();

        HttpSessionAttributes(HttpSession session) {
            this.session = session;
        }

        @Override
        public Object getAttribute(String name, int scope) {
            if (scope != SCOPE_SESSION) {
                return request.get(name);
            }
            try {
                return session.getAttribute(name);
            } catch (IllegalStateException e) {
                return null; // the session is invalid
            }
        }

        @Override
        public void setAttribute(String name, Object value, int scope) {
            if (scope != SCOPE_SESSION) {
                request.put(name, value);
                return;
            }
            session.setAttribute(name, value);
        }

        @Override
        public void removeAttribute(String name, int scope) {
            if (scope != SCOPE_SESSION) {
                request.remove(name);
                return;
            }
            try {
                session.removeAttribute(name);
            } catch (IllegalStateException e) {
                // the session is invalid
            }
        }

        @Override
        public String[] getAttributeNames(int scope) {
            if (scope != SCOPE_SESSION) {
                return request.keySet().toArray(String[]::new);
            }
            return Collections.list(session.getAttributeNames()).toArray(String[]::new);
        }

        @Override
        public void registerDestructionCallback(String name, Runnable callback, int scope) {
            if (scope == SCOPE_SESSION) {
                // as ServletRequestAttributes does: a listener object in the session runs the callback when it is unbound
                session.setAttribute(ServletRequestAttributes.DESTRUCTION_CALLBACK_NAME_PREFIX + name, new DestructionCallback(callback));
            }
        }

        @Override
        public Object resolveReference(String key) {
            return REFERENCE_SESSION.equals(key) ? session : null;
        }

        @Override
        public String getSessionId() {
            return session.getId();
        }

        @Override
        public Object getSessionMutex() {
            return WebUtils.getSessionMutex(session);
        }
    }

    /** Runs the destruction callback of a session bean when the session drops it (as Spring's own listener does). */
    private record DestructionCallback(Runnable callback) implements HttpSessionBindingListener, Serializable {
        @Override
        public void valueUnbound(HttpSessionBindingEvent event) {
            callback.run();
        }
    }
}
