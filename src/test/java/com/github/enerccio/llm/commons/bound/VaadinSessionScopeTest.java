package com.github.enerccio.llm.commons.bound;

import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.WrappedHttpSession;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A task of {@code ui.access} that a worker thread runs has no request: the session beans are those of the HTTP session of the
 * Vaadin session the thread holds.
 */
class VaadinSessionScopeTest extends PlatformUITestBase {

    private final VaadinSessionScope scope = new VaadinSessionScope();

    @Autowired
    private ConfigurableApplicationContext context;

    @Test
    void theBeanReplacesTheSessionScopeOfTheContext() {
        assertThat(context.getBeanFactory().getRegisteredScope(WebApplicationContext.SCOPE_SESSION))
                .isInstanceOf(VaadinSessionScope.class);
    }

    private static HttpSession httpSession() {
        return ((WrappedHttpSession) VaadinSession.getCurrent().getSession()).getHttpSession();
    }

    @Test
    void withoutARequestTheBeansAreThoseOfTheHeldVaadinSession() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.resetRequestAttributes();
        try {
            Object bean = scope.get("scopedTarget.worker", Object::new);
            assertThat(scope.get("scopedTarget.worker", Object::new)).isSameAs(bean);
            assertThat(httpSession().getAttribute("scopedTarget.worker")).isSameAs(bean);
            assertThat(scope.getConversationId()).isEqualTo(httpSession().getId());
            assertThat(RequestContextHolder.getRequestAttributes()).as("nothing is left on the thread").isNull();

            assertThat(scope.remove("scopedTarget.worker")).isSameAs(bean);
            assertThat(httpSession().getAttribute("scopedTarget.worker")).isNull();
        } finally {
            RequestContextHolder.setRequestAttributes(request);
        }
    }

    @Test
    void aRequestContextIsUsedAsBefore() {
        Object bean = scope.get("scopedTarget.requestBean", Object::new);
        assertThat(RequestContextHolder.currentRequestAttributes().getAttribute("scopedTarget.requestBean",
                RequestAttributes.SCOPE_SESSION)).isSameAs(bean);
    }

    @Test
    void withoutARequestOrAHeldVaadinSessionThereIsNoScope() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.resetRequestAttributes();
        VaadinSession session = VaadinSession.getCurrent();
        session.unlock();
        try {
            assertThatThrownBy(() -> scope.get("scopedTarget.none", Object::new)).isInstanceOf(IllegalStateException.class);
        } finally {
            session.lock();
            RequestContextHolder.setRequestAttributes(request);
        }
    }
}
