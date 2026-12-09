package com.github.enerccio.llm.commons.domain.webhook;

import java.time.LocalDateTime;
import java.util.List;

/**
 * What an application (or an extension) gives the webhooks: the events it sends and the scheduled ones it makes. A bean of the
 * application; every bean of this type is asked ({@code WebhookService.eventTypes()}).
 */
public interface WebhookEventSource {

    /** The events, in the order the settings list them (without {@link WebhookEventType#PING}). */
    List<? extends WebhookEventType> eventTypes();

    /**
     * Makes the scheduled events due at the time (an event of an hour, a weekly summary) for the current user, who has a webhook
     * on: called every minute by the webhooks' worker, in a request context of the user. A scheduled event remembers that it
     * was sent ({@code Webhook.getSentFor} / {@code setSentFor}, {@code WebhookService.saveMarks}) so it goes once a day or a
     * week. Does nothing by default.
     */
    default void runScheduled(LocalDateTime now) throws Exception {
    }
}
