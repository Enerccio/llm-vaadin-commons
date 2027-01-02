package com.github.enerccio.llm.commons.ui;

import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import com.vaadin.flow.server.Command;
import com.vaadin.flow.shared.communication.PushMode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** The server's side of the check of the push connection: what it does on the events of the page. */
class PushCheckTest {

    private final List<Runnable> later = new ArrayList<>();
    private int pushes;

    private final UI ui = new UI() {
        private PushMode mode = PushMode.AUTOMATIC;

        @Override
        public com.vaadin.flow.component.PushConfiguration getPushConfiguration() {
            return (com.vaadin.flow.component.PushConfiguration) java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{com.vaadin.flow.component.PushConfiguration.class}, (_, method, args) -> {
                        if (method.getName().equals("setPushMode")) {
                            mode = (PushMode) args[0];
                        }
                        return method.getName().equals("getPushMode") ? mode : null;
                    });
        }

        @Override
        public Future<Void> access(Command command) {
            command.execute();
            return null;
        }

        @Override
        public void push() {
            pushes++;
        }
    };

    @BeforeEach
    void listen() {
        new PushCheck(ui, later::add).listen();
    }

    private void fire(String event) {
        ObjectNode data = JacksonUtils.createObjectNode();
        data.put("event.detail", 7);
        ui.getElement().getNode().getFeature(ElementListenerMap.class).fireEvent(new DomEvent(ui.getElement(), event, data));
    }

    private PushMode mode() {
        return ui.getPushConfiguration().getPushMode();
    }

    @Test
    void aQuestionIsAnsweredByAPushAfterTheRequest() {
        fire(PushCheck.ASK);
        assertThat(pushes).isZero();
        assertThat(later).hasSize(1);

        later.getFirst().run();
        assertThat(pushes).isEqualTo(1);
        assertThat(mode()).isEqualTo(PushMode.AUTOMATIC);
    }

    @Test
    void aLostConnectionIsSwitchedOffAndOn() {
        fire(PushCheck.LOST);
        assertThat(mode()).isEqualTo(PushMode.DISABLED);
        // told twice: the mode to go back to is kept
        fire(PushCheck.LOST);
        fire(PushCheck.AGAIN);
        assertThat(mode()).isEqualTo(PushMode.AUTOMATIC);
    }

    @Test
    void aPageThatWentAwayInBetweenGetsItsPushBackWithTheNextQuestion() {
        fire(PushCheck.LOST);
        fire(PushCheck.ASK);
        assertThat(mode()).isEqualTo(PushMode.AUTOMATIC);
    }

    @Test
    void aPageIsWatchedOnceAndOnlyWithPush() {
        ui.getPushConfiguration().setPushMode(PushMode.DISABLED);
        PushCheck.install(ui);
        assertThat(ComponentUtil.getData(ui, PushCheck.class)).isNull();

        // the push of the application is applied after the listeners of a new page
        ui.getPushConfiguration().setPushMode(PushMode.AUTOMATIC);
        PushCheck.install(ui);
        PushCheck first = ComponentUtil.getData(ui, PushCheck.class);
        assertThat(first).isNotNull();
        PushCheck.install(ui);
        assertThat(ComponentUtil.getData(ui, PushCheck.class)).isSameAs(first);
    }
}
