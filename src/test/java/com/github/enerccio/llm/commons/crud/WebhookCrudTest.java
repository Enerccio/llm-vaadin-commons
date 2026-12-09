package com.github.enerccio.llm.commons.crud;

import com.github.enerccio.llm.commons.domain.model.impl.Webhook;
import com.github.enerccio.llm.commons.domain.service.OwnedService;
import com.github.enerccio.llm.commons.domain.service.WebhookService;
import com.github.enerccio.llm.commons.test.TestWebhookEvents.Event;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookCrudTest extends ExtendableCrudContract<Webhook> {

    @Autowired
    private WebhookService service;

    @Override
    protected OwnedService<Webhook, ?> service() {
        return service;
    }

    @Override
    protected Webhook newEntity() {
        Webhook w = new Webhook();
        w.setName("Assistant");
        w.setUrl("https://example.com/hook");
        w.setEnabled(true);
        w.setSecret("a-secret");
        w.setEventCodes(Set.of("test.happened", "ping"));
        w.setHour(Event.DAILY, 19);
        return w;
    }

    @Override
    protected void assertCreated(Webhook loaded) {
        assertThat(loaded.getName()).isEqualTo("Assistant");
        assertThat(loaded.getUrl()).isEqualTo("https://example.com/hook");
        assertThat(loaded.isEnabled()).isTrue();
        // stored encrypted, read back as it was
        assertThat(loaded.getSecret()).isEqualTo("a-secret");
        // ping is never stored: every webhook gets it
        assertThat(loaded.getEventCodes()).containsExactly("test.happened");
        assertThat(loaded.getHour(Event.DAILY)).isEqualTo(19);
        assertThat(loaded.getHours()).isEqualTo(Map.of("test.daily", 19));
        assertThat(loaded.getHour(Event.HAPPENED)).isNull();
    }

    @Override
    protected void modify(Webhook entity) {
        entity.setEnabled(false);
        entity.setSentFor(Event.DAILY, "2026-05-01");
        entity.setHour(Event.DAILY, null);
    }

    @Override
    protected void assertModified(Webhook loaded) {
        assertThat(loaded.isEnabled()).isFalse();
        assertThat(loaded.getSentFor(Event.DAILY)).isEqualTo("2026-05-01");
        assertThat(loaded.getHour(Event.DAILY)).isEqualTo(9);
    }
}
