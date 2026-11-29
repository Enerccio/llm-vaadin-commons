package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.domain.service.command.BaseCommandScope;
import com.github.enerccio.llm.commons.domain.service.command.CommandContext;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link ApiTargets#NONE}: no collection and no list, a command for a target is not found, and the scope of a command for none
 * answers each question with what the caller sent, never once the command was stopped.
 */
class ApiTargetsTest {

    private static CommandContext context(boolean terminated) {
        return (CommandContext) Proxy.newProxyInstance(ApiTargetsTest.class.getClassLoader(), new Class<?>[]{CommandContext.class},
                (proxy, method, args) -> method.getName().equals("isTerminated") ? terminated : null);
    }

    @Test
    void noneHasNoTargets() throws Exception {
        ApiTargets none = ApiTargets.NONE;

        assertThat(none.collection()).isNull();
        assertThat(none.list(null)).isEmpty();
        assertThat(none.listQuery()).isEmpty();
        assertThat(none.newSessionPoint()).isNotNull();
        assertThatThrownBy(() -> none.scope("some-uuid", new SessionPoint(), true))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(404));
    }

    @Test
    void theScopeOfNothingAnswersWithWhatTheCallerSent() throws Exception {
        BaseCommandScope yes = ApiTargets.NONE.scope(null, new SessionPoint(), true);
        BaseCommandScope no = ApiTargets.NONE.scope(null, new SessionPoint(), false);

        assertThat(yes.isAgent()).isFalse();
        assertThat(yes.confirm(context(false), "Delete?")).isTrue();
        assertThat(yes.confirm(context(true), "Delete?")).as("a stopped command asks nothing").isFalse();
        assertThat(no.confirm(context(false), "Delete?")).isFalse();
    }

    @Test
    void theDescriptionTextsFollowTheCollection() {
        ApiTargets items = new ApiTargets() {
            @Override
            public String collection() {
                return "items";
            }

            @Override
            public String item() {
                return "item";
            }
        };

        assertThat(items.listSummary()).isEqualTo("The items of the user");
        assertThat(items.itemDescription()).isEqualTo("The uuid of one of GET /items");
        assertThat(items.runDescription()).contains("item");
    }
}
