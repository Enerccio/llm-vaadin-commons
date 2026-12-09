package com.github.enerccio.llm.commons.test;

import com.github.enerccio.llm.commons.domain.model.impl.Webhook;
import com.github.enerccio.llm.commons.domain.service.WebhookService;
import com.github.enerccio.llm.commons.domain.webhook.WebhookEventSource;
import com.github.enerccio.llm.commons.domain.webhook.WebhookEventType;
import com.github.enerccio.llm.commons.loc.L;
import com.github.enerccio.llm.commons.loc.LocalizationKey;
import com.google.gson.JsonObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;

import java.time.LocalDateTime;
import java.util.List;

/** The webhook events of the platform's tests: one sent when a test says so, one scheduled at an hour of the day. */
public class TestWebhookEvents implements WebhookEventSource {

    /** The events. */
    public enum Event implements WebhookEventType {
        HAPPENED("test.happened", null),
        DAILY("test.daily", 9);

        private final String code;
        private final Integer hour;

        Event(String code, Integer hour) {
            this.code = code;
            this.hour = hour;
        }

        @Override
        public String getCode() {
            return code;
        }

        @Override
        public LocalizationKey getLabel() {
            return L.LABEL_NAME;
        }

        @Override
        public Integer getDefaultHour() {
            return hour;
        }
    }

    @Autowired
    @Lazy
    private WebhookService webhookService;

    @Override
    public List<? extends WebhookEventType> eventTypes() {
        return List.of(Event.values());
    }

    @Override
    public void runScheduled(LocalDateTime now) throws Exception {
        String day = now.toLocalDate().toString();
        for (Webhook webhook : webhookService.listeners(Event.DAILY)) {
            if (now.getHour() >= webhook.getHour(Event.DAILY) && !day.equals(webhook.getSentFor(Event.DAILY))) {
                JsonObject data = new JsonObject();
                data.addProperty("hour", now.getHour());
                webhookService.publish(Event.DAILY, now.toLocalDate(), data, List.of(webhook));
                webhook.setSentFor(Event.DAILY, day);
                webhookService.saveMarks(webhook);
            }
        }
    }
}
