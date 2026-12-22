package com.github.enerccio.llm.commons.domain.service;

import com.github.enerccio.llm.commons.domain.model.impl.Webhook;
import com.github.enerccio.llm.commons.domain.model.impl.WebhookDelivery;
import com.github.enerccio.llm.commons.domain.repository.WebhookRepository;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.webhook.WebhookEventSource;
import com.github.enerccio.llm.commons.domain.webhook.WebhookEventType;
import com.google.gson.JsonObject;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The current user's webhooks (the settings' Webhooks, {@code WebhooksView}) and the events sent to them: a POST of a JSON
 * envelope ({@code id, type, version, createdAt, user, actor, day, data}) signed with the webhook's secret
 * ({@code X-<Id>-Signature: sha256=<hex HMAC-SHA256(secret, timestamp + "." + body)>}, see {@code WebhookSender}). The events
 * are the application's ({@link WebhookEventSource} beans) and {@link WebhookEventType#PING}. An event is stored as a delivery
 * per webhook in the transaction that caused it and sent after it commits, off the request thread; an answer other than
 * 2xx (or none, or one that does not end within the time of an attempt) is tried again with the same id after
 * {@link #RETRY_MINUTES}, then given up.
 * <p>
 * Only a user with the platform's permission {@code NOTIFICATIONS} (or an administrator) has webhooks; the server calls
 * only public addresses unless the permission allows local ones (the platform's {@code OutboundAddressGuard}).
 */
public interface WebhookService extends ExtendableService<Webhook, WebhookRepository> {

    /** The version of the envelope. */
    int VERSION = 1;

    /** The minutes after a failed attempt the next one is made; after the last one the delivery is given up. */
    int[] RETRY_MINUTES = {1, 5, 30, 120, 720};

    /**
     * The seconds the {@code ping} of {@link #queueTest} is left to the one who queued it ({@link #sendTest},
     * {@link #attempt}): only after them does the background sender take it, as a delivery nobody sent.
     */
    int TEST_WAIT_SECONDS = 120;

    /** A new webhook and its secret, shown once. */
    record Created(Webhook webhook, String secret) {
    }

    /** Whether the user may have webhooks: an administrator, or the permission {@code NOTIFICATIONS}. */
    boolean mayUse(User user) throws Exception;

    /** Whether the server may call addresses on its own machine and private networks for the user. */
    boolean mayUseLocalAddresses(User user) throws Exception;

    /**
     * What is wrong with the address for the current user: not http(s), no host, too long, or (without the permission
     * for local addresses) on the server's machine or its network. Without that permission the host is looked up (the
     * network): call it outside a transaction.
     *
     * @return null when it can be called
     */
    String checkUrl(String url) throws Exception;

    /** The events of the application, in the order of its sources (without {@code ping}). */
    List<WebhookEventType> eventTypes();

    /** The event of the code ({@code ping} too), {@code null} for an unknown one. */
    WebhookEventType eventType(String code);

    /**
     * Creates a webhook of the current user with a new secret. The address is checked ({@link #checkUrl}) before the
     * transaction that saves it begins, so the lookup of its host holds up no other writer; a caller that is in a
     * transaction of its own has the lookup inside it, so call this outside one.
     *
     * @param events the codes of the events it is told about
     * @param hours  the hours of the scheduled events by their code ({@code null} values and missing events: the default)
     */
    Created create(String name, String url, boolean enabled, Set<String> events, Map<String, Integer> hours) throws Exception;

    /** Changes the user's webhook (as {@link #create}, the address checked outside the transaction too); the secret stays. */
    Webhook update(Webhook webhook, String name, String url, boolean enabled, Set<String> events, Map<String, Integer> hours)
            throws Exception;

    /** Gives the user's webhook a new secret; the old one stops signing at once. */
    String newSecret(Webhook webhook) throws Exception;

    /** Deletes the user's webhook (to the trash); its deliveries waiting are not sent. */
    void remove(Webhook webhook) throws Exception;

    /** The user's webhook's latest deliveries, the newest first. */
    List<WebhookDelivery> recentDeliveries(Webhook webhook, int max) throws Exception;

    /**
     * Sends {@code ping} to the user's webhook now, on this thread, once (no retries). It returns within the time of an
     * attempt ({@code WebhookSender.setAttemptTimeout}).
     *
     * @return the delivery with its answer
     */
    WebhookDelivery sendTest(Webhook webhook) throws Exception;

    /**
     * Stores the {@code ping} of {@link #sendTest} for the user's webhook; the delivery's id, for {@link #attempt}. The
     * background sender leaves it alone for {@link #TEST_WAIT_SECONDS}, so it is sent once, by the caller; one still
     * waiting after that (its sender is gone) is sent by the background sender, once.
     */
    long queueTest(Webhook webhook) throws Exception;

    /** The delivery as stored, {@code null} when there is none. */
    WebhookDelivery findDelivery(long delivery) throws Exception;

    /** The current user's webhooks that are on and want the event; empty when the user may not have webhooks. */
    List<Webhook> listeners(WebhookEventType event) throws Exception;

    /**
     * Queues the event for the current user's webhooks that want it; sent once the transaction commits.
     *
     * @param day  the day the event is about, {@code null} when none
     * @param data the event's data
     */
    void publish(WebhookEventType event, LocalDate day, JsonObject data) throws Exception;

    /** As {@link #publish(WebhookEventType, LocalDate, JsonObject)}, to these webhooks of the current user only. */
    void publish(WebhookEventType event, LocalDate day, JsonObject data, Collection<Webhook> to) throws Exception;

    /** Saves the scheduled events' marks of the webhook (no change of the user's). */
    void saveMarks(Webhook webhook) throws Exception;

    // --- the sender (no user: the application's own work) ---

    /** The deliveries due at the time (epoch milliseconds), the oldest first. */
    List<WebhookDelivery> findDue(long now, int max) throws Exception;

    /** As {@link #findDue(long, int)}, without the deliveries of the users of these ids ({@code null} or empty: of none). */
    List<WebhookDelivery> findDue(long now, int max, Collection<Long> withoutOwners) throws Exception;

    /** Every user's webhooks that are on. */
    List<Webhook> findAllEnabled() throws Exception;

    /** What an attempt sends: the address, the secret and the body, and whether local addresses may be called. */
    record Outgoing(long delivery, String url, String secret, String eventId, String type, String body, boolean local) {
    }

    /**
     * What the delivery's next attempt sends, {@code null} when it is not to be sent: given up at once when its webhook is
     * gone or off, its secret can't be read, or its user may no longer have webhooks.
     */
    Outgoing prepare(long delivery, long now) throws Exception;

    /**
     * Stores the answer of an attempt: delivered (a 2xx status), or waiting for the next attempt, or failed (the last
     * attempt, or a test).
     *
     * @param status the HTTP status, {@code null} when there was no answer
     * @param error  why it failed, {@code null} when it did not
     */
    WebhookDelivery record(long delivery, Integer status, String error, long now) throws Exception;

    /**
     * Makes the delivery's next attempt now (off any transaction: the call is not made inside one). An attempt cut off
     * by an interrupt of the thread (the server stops) is not stored: the delivery waits as it did.
     */
    WebhookDelivery attempt(long delivery, long now) throws Exception;

    /** Deletes for good the deliveries made before the time that are no longer waiting; how many. */
    int purgeBefore(java.util.Date before) throws Exception;
}
