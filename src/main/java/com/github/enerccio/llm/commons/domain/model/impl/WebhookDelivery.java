package com.github.enerccio.llm.commons.domain.model.impl;

import com.github.enerccio.llm.commons.domain.model.ExtendableEntity;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference;
import com.github.enerccio.llm.commons.domain.traits.CleanupReference.Policy;
import com.github.enerccio.llm.commons.domain.traits.ExtendedAttribute;
import com.github.enerccio.llm.commons.domain.webhook.WebhookDeliveryStatus;
import jakarta.persistence.*;

/**
 * An event on its way to one webhook: the body as it is signed and sent, the attempts and the last answer. Stored before
 * the first attempt, so a restart does not lose it; the same event id is sent at every attempt. Table {@code webhook_deliveries}.
 */
@Entity
@Table(name = "webhook_deliveries")
public class WebhookDelivery extends ExtendableEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "webhook_id", nullable = false)
    @CleanupReference(Policy.OWNED_BY)
    private Webhook webhook;

    /** The envelope's id (a uuid), {@code X-<Application>-Delivery}. */
    @Column(nullable = false, length = 36)
    private String eventId;

    /** The event's code. */
    @Column(nullable = false, length = 40)
    private String type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private WebhookDeliveryStatus status;

    @Column(nullable = false)
    private int attempts;

    /** When the next attempt is due, epoch milliseconds; {@code null} once delivered or given up. */
    private Long nextAttempt;

    /** The JSON envelope, exactly as signed. */
    @ExtendedAttribute
    @Transient
    private String body;

    /** The HTTP status of the last answer, {@code null} when there was none. */
    @ExtendedAttribute
    @Transient
    private Integer statusCode;

    /** Why the last attempt failed (never the URL). */
    @ExtendedAttribute
    @Transient
    private String error;

    /** When the last attempt was made, epoch milliseconds. */
    @ExtendedAttribute
    @Transient
    private Long lastAttempt;

    public Webhook getWebhook() {
        return webhook;
    }

    public void setWebhook(Webhook webhook) {
        this.webhook = webhook;
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public WebhookDeliveryStatus getStatus() {
        return status;
    }

    public void setStatus(WebhookDeliveryStatus status) {
        this.status = status;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public Long getNextAttempt() {
        return nextAttempt;
    }

    public void setNextAttempt(Long nextAttempt) {
        this.nextAttempt = nextAttempt;
    }

    public String getBody() {
        return body;
    }

    public void setBody(String body) {
        this.body = body;
    }

    public Integer getStatusCode() {
        return statusCode;
    }

    public void setStatusCode(Integer statusCode) {
        this.statusCode = statusCode;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public Long getLastAttempt() {
        return lastAttempt;
    }

    public void setLastAttempt(Long lastAttempt) {
        this.lastAttempt = lastAttempt;
    }
}
