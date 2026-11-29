package com.github.enerccio.llm.commons.ui;

import com.vaadin.flow.component.UI;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link UIPushGuard}: a push that pushes the same UI again is not repeated, a later push is, and a failed one is forgotten. */
class UIPushGuardTest {

    private static final class CountingUI extends UI {
        final AtomicInteger pushes = new AtomicInteger();
        volatile boolean fail;

        @Override
        public void push() {
            pushes.incrementAndGet();
            if (fail) {
                throw new IllegalStateException("on purpose");
            }
            // a listener of the push that pushes again
            UIPushGuard.push(this);
        }
    }

    @Test
    void aPushInsideAPushOfTheSameUIIsSkipped() {
        CountingUI ui = new CountingUI();

        UIPushGuard.push(ui);
        assertThat(ui.pushes).hasValue(1);

        UIPushGuard.push(ui);
        assertThat(ui.pushes).as("the next push is a push").hasValue(2);
    }

    @Test
    void anotherUIIsPushedInsideAPush() {
        CountingUI other = new CountingUI();
        UI ui = new UI() {
            @Override
            public void push() {
                UIPushGuard.push(other);
            }
        };

        UIPushGuard.push(ui);

        assertThat(other.pushes).hasValue(1);
    }

    @Test
    void aFailedPushIsForgotten() {
        CountingUI ui = new CountingUI();
        ui.fail = true;
        assertThatThrownBy(() -> UIPushGuard.push(ui)).isInstanceOf(IllegalStateException.class);

        ui.fail = false;
        UIPushGuard.push(ui);

        assertThat(ui.pushes).hasValue(2);
    }
}
