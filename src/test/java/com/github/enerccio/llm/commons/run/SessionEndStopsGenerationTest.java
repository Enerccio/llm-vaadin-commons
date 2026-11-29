package com.github.enerccio.llm.commons.run;

import com.github.enerccio.llm.commons.domain.service.run.Runs;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.server.VaadinSession;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * When a session ends (a logout, a password change), the generations its pages started are stopped; the agents and other
 * runs of the user keep going, and so do the generations of the user's other sessions.
 */
class SessionEndStopsGenerationTest {

    /** A page of a session, without a running Vaadin service. */
    private static UI page(VaadinSession session) {
        return new UI() {
            @Override
            public VaadinSession getSession() {
                return session;
            }
        };
    }

    @AfterEach
    void reset() {
        Runs.reset();
    }

    @Test
    void theGenerationsOfTheEndedSessionStopTheRestGoesOn() {
        VaadinSession ended = new VaadinSession(null);
        VaadinSession other = new VaadinSession(null);
        UI endedPage = page(ended);
        UI otherPage = page(other);
        AtomicInteger stopped = new AtomicInteger();
        Runs.Run generation = Runs.run(Runs.GENERATION, () -> "g").page(endedPage).onStop(stopped::incrementAndGet).start();
        Runs.Run command = Runs.run(Runs.GENERATION_COMMAND, () -> "c").page(endedPage).onStop(stopped::incrementAndGet).start();
        Runs.Run agent = Runs.run(Runs.AGENT, () -> "a").page(endedPage).onStop(stopped::incrementAndGet).start();
        Runs.Run elsewhere = Runs.run(Runs.GENERATION, () -> "o").page(otherPage).onStop(stopped::incrementAndGet).start();

        assertThat(Runs.stopGenerationsOf(ended)).containsExactly(generation, command);

        assertThat(stopped).hasValue(2);
        assertThat(generation.isStopping()).isTrue();
        assertThat(command.isStopping()).isTrue();
        assertThat(agent.isStopping()).as("an agent keeps going").isFalse();
        assertThat(elsewhere.isStopping()).as("the generation of another session keeps going").isFalse();
        assertThat(Runs.stopGenerationsOf(null)).isEmpty();
    }
}
