package com.github.enerccio.llm.commons.ui.widgets;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.internal.JacksonUtils;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import com.vaadin.flow.internal.nodefeature.InertData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationTest {

    @AfterEach
    void leave() {
        UI.setCurrent(null);
    }

    private static Stream<Component> all(Component component) {
        return Stream.concat(Stream.of(component), component.getChildren().flatMap(NotificationTest::all));
    }

    @Test
    void theButtonClosesItAlsoUnderAModalWindowOpenedLater() {
        UI page = new UI();
        UI.setCurrent(page);
        com.vaadin.flow.component.notification.Notification error = Notification.create("It failed", 0, true,
                com.vaadin.flow.component.notification.NotificationVariant.LUMO_ERROR);
        page.add(error);
        error.open();
        Button close = all(error).filter(Button.class::isInstance).map(Button.class::cast).findFirst().orElseThrow();
        // what a modal window does to the rest of the page: the server drops the events of it
        page.getElement().getNode().getFeature(InertData.class).setInertSelf(true);
        page.getInternals().getStateTree().collectChanges(_ -> {
        });
        assertThat(close.getElement().getNode().isInert()).isTrue();

        close.getElement().getNode().getFeature(ElementListenerMap.class)
                .fireEvent(new DomEvent(close.getElement(), "click", JacksonUtils.createObjectNode()));

        assertThat(error.isOpened()).isFalse();
    }
}
