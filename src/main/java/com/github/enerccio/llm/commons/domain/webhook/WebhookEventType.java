package com.github.enerccio.llm.commons.domain.webhook;

import com.github.enerccio.llm.commons.loc.LocalizationKey;

/**
 * An event an application tells its users' webhooks about ({@code WebhookService}). The application lists its events through a
 * {@link WebhookEventSource} bean; the platform adds {@link #PING}, the test of the settings.
 * <p>
 * The {@link #getCode() code} is the envelope's {@code type} and the {@code X-<Application>-Event} header, and is stored in a
 * webhook's events and in the deliveries: never rename one.
 */
public interface WebhookEventType {

    /** The test of the settings' Send test: always sent, whatever events the webhook has, never chosen. */
    WebhookEventType PING = new WebhookEventType() {
        @Override
        public String getCode() {
            return "ping";
        }

        @Override
        public LocalizationKey getLabel() {
            return com.github.enerccio.llm.commons.loc.L.ENUM_WEBHOOK_EVENT_PING;
        }

        @Override
        public String toString() {
            return getCode();
        }
    };

    /** The code: lower case, words separated by dots ({@code diary.entry.added}). */
    String getCode();

    /** The name the settings show. */
    LocalizationKey getLabel();

    /**
     * The hour (0–23 of the user's day) of an event the application makes once a day on a schedule
     * ({@link WebhookEventSource#runScheduled}); each webhook may set its own ({@code Webhook.getHour}). {@code null} (the default)
     * for an event that is not scheduled: the settings show no hour for it.
     */
    default Integer getDefaultHour() {
        return null;
    }
}
