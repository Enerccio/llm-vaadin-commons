package com.github.enerccio.llm.commons.bound;

import com.github.enerccio.llm.commons.test.PlatformUITestBase;
import com.vaadin.flow.server.VaadinSession;
import com.vaadin.flow.server.WrappedHttpSession;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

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
    void aRequestOfTheHeldSessionIsUsedAsItIs() {
        RequestAttributes before = RequestContextHolder.getRequestAttributes();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(new MockHttpSession(null, httpSession().getId()));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            Object bean = scope.get("scopedTarget.requestBean", Object::new);
            assertThat(request.getSession().getAttribute("scopedTarget.requestBean")).isSameAs(bean);
            assertThat(httpSession().getAttribute("scopedTarget.requestBean")).isNull();
        } finally {
            RequestContextHolder.setRequestAttributes(before);
        }
    }

    @Test
    void aTaskForThePageOfAnotherSessionHasTheBeansOfThatPage() {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        Object own = new Object();
        MockHttpServletRequest other = new MockHttpServletRequest();
        other.getSession(true).setAttribute("scopedTarget.whose", "the other's");
        httpSession().setAttribute("scopedTarget.whose", own);
        RequestAttributes others = new ServletRequestAttributes(other);
        RequestContextHolder.setRequestAttributes(others);
        try {
            assertThat(scope.get("scopedTarget.whose", Object::new)).isSameAs(own);
            assertThat(scope.getConversationId()).isEqualTo(httpSession().getId());
            assertThat(RequestContextHolder.getRequestAttributes()).as("the request's context is put back").isSameAs(others);

            RequestContextHolder.setRequestAttributes(ThreadCopyRequestAttributes.create());
            assertThat(scope.get("scopedTarget.whose", Object::new)).as("a worker of the other").isSameAs(own);

            RequestContextHolder.setRequestAttributes(others);
            assertThat(scope.remove("scopedTarget.whose")).isSameAs(own);
            assertThat(other.getSession().getAttribute("scopedTarget.whose")).isEqualTo("the other's");
        } finally {
            RequestContextHolder.setRequestAttributes(request);
            httpSession().removeAttribute("scopedTarget.whose");
        }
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
