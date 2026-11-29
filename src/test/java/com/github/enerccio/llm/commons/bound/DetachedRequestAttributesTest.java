package com.github.enerccio.llm.commons.bound;

import com.github.enerccio.llm.commons.domain.security.model.User;
import org.junit.jupiter.api.Test;
import org.springframework.web.context.request.RequestAttributes;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link DetachedRequestAttributes}: the context of work without a browser starts with a copy of the user and the session
 * point, keeps the two scopes apart, and its close runs the destruction callbacks but keeps the user and the session point.
 */
class DetachedRequestAttributesTest {

    private static final class Work extends DetachedRequestAttributes {
        Work(User user, SessionPoint point) {
            super("work", user, point);
        }
    }

    private static User user() {
        User user = new User();
        user.setId(7L);
        user.setUuid("u-7");
        user.setLogin("writer");
        user.setFullName("A Writer");
        user.setAdmin(true);
        user.setPasswordHash("secret hash");
        return user;
    }

    @Test
    void itStartsWithACopyOfTheUserAndTheSessionPoint() {
        User user = user();
        SessionPoint point = new SessionPoint();
        Work work = new Work(user, point);

        User copy = (User) work.getAttribute(DetachedRequestAttributes.USER_TARGET_NAME, RequestAttributes.SCOPE_SESSION);
        assertThat(copy).isNotSameAs(user);
        assertThat(copy.getId()).isEqualTo(7L);
        assertThat(copy.getUuid()).isEqualTo("u-7");
        assertThat(copy.getLogin()).isEqualTo("writer");
        assertThat(copy.isAdmin()).isTrue();
        assertThat(copy.getPasswordHash()).as("not what the login does not put into a session").isNull();
        assertThat(work.getSessionPoint()).isSameAs(point);
        assertThat(work.getSessionId()).startsWith("work-");
        assertThat(new Work(user, point).getSessionId()).isNotEqualTo(work.getSessionId());
        assertThat(work.getSessionMutex()).isNotNull();
    }

    @Test
    void aUserAndASessionPointAreNeeded() {
        assertThatThrownBy(() -> new Work(null, new SessionPoint())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Work(user(), null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theScopesAreApart() {
        Work work = new Work(user(), new SessionPoint());

        work.setAttribute("a", 1, RequestAttributes.SCOPE_REQUEST);
        work.setAttribute("b", 2, RequestAttributes.SCOPE_SESSION);

        assertThat(work.getAttribute("a", RequestAttributes.SCOPE_SESSION)).isNull();
        assertThat(work.getAttribute("a", RequestAttributes.SCOPE_REQUEST)).isEqualTo(1);
        assertThat(work.getAttributeNames(RequestAttributes.SCOPE_SESSION)).contains("b", DetachedRequestAttributes.USER_TARGET_NAME);
        work.removeAttribute("b", RequestAttributes.SCOPE_SESSION);
        assertThat(work.getAttribute("b", RequestAttributes.SCOPE_SESSION)).isNull();
        assertThat(work.resolveReference("request")).isNull();
    }

    @Test
    void theCloseRunsTheCallbacksAndKeepsTheUser() {
        Work work = new Work(user(), new SessionPoint());
        List<String> destroyed = new ArrayList<>();
        work.setAttribute("bean", "x", RequestAttributes.SCOPE_SESSION);
        work.registerDestructionCallback("bean", () -> destroyed.add("bean"), RequestAttributes.SCOPE_SESSION);
        work.setAttribute("req", "y", RequestAttributes.SCOPE_REQUEST);
        work.registerDestructionCallback("req", () -> destroyed.add("req"), RequestAttributes.SCOPE_REQUEST);
        work.setAttribute("removed", "z", RequestAttributes.SCOPE_SESSION);
        work.registerDestructionCallback("removed", () -> destroyed.add("removed"), RequestAttributes.SCOPE_SESSION);
        work.removeAttribute("removed", RequestAttributes.SCOPE_SESSION);

        work.close();
        work.close();

        assertThat(destroyed).as("once each, the request first, not a removed one").containsExactly("req", "bean");
        assertThat(work.getAttribute("bean", RequestAttributes.SCOPE_SESSION)).isNull();
        assertThat(work.getAttribute("req", RequestAttributes.SCOPE_REQUEST)).isNull();
        assertThat(work.getAttribute(DetachedRequestAttributes.USER_TARGET_NAME, RequestAttributes.SCOPE_SESSION)).isNotNull();
        assertThat(work.getSessionPoint()).isNotNull();
    }
}
