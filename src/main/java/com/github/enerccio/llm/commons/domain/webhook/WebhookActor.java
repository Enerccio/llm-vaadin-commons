package com.github.enerccio.llm.commons.domain.webhook;

import com.github.enerccio.llm.commons.domain.security.model.ApiKey;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.google.gson.JsonObject;

import java.util.Locale;

/**
 * Who made the change a webhook's event is about, when it was a call of the HTTP API (or of the MCP server): the credential it came with. {@code ApiDispatcher} sets it for the time of the call
 * on the thread that runs it, and the envelope of an event queued meanwhile has it as {@code actor}, so a receiver can tell
 * its own changes from the others'. A change made in the web app, by a schedule or by the application itself has no actor.
 *
 * @param key  the uuid of the credential ({@code GET /api/v1/me} → {@code key.uuid} gives a caller its own); a device's access
 *             token is a new credential each time it is refreshed, so only a key the user made keeps it
 * @param name the name of the credential
 * @param kind {@code key} (the user made it), {@code oauth} (a device's access token) or {@code local} (a client on the
 *             server's machine)
 */
public record WebhookActor(String key, String name, String kind) {

    private static final ThreadLocal<WebhookActor> CURRENT = new ThreadLocal<>();

    /** The actor of the principal's credential, null for a call without one. */
    public static WebhookActor of(ApiKeyService.Principal principal) {
        ApiKey key = principal == null ? null : principal.key();
        if (key == null) {
            return null;
        }
        return new WebhookActor(key.getUuid(), key.getName(), key.getKind() == null ? "key" : key.getKind().name().toLowerCase(Locale.ROOT));
    }

    /** The actor of the call running on this thread, null for none. */
    public static WebhookActor current() {
        return CURRENT.get();
    }

    /**
     * Makes the principal's credential the actor of what this thread does until the scope is closed; the one before comes
     * back then.
     */
    public static Scope enter(ApiKeyService.Principal principal) {
        WebhookActor before = CURRENT.get();
        WebhookActor actor = of(principal);
        if (actor == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(actor);
        }
        return () -> {
            if (before == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(before);
            }
        };
    }

    /** The envelope's {@code actor}. */
    public JsonObject json() {
        JsonObject json = new JsonObject();
        json.addProperty("key", key);
        json.addProperty("name", name);
        json.addProperty("kind", kind);
        return json;
    }

    /** Ends {@link #enter}; closing it does not throw. */
    @FunctionalInterface
    public interface Scope extends AutoCloseable {
        @Override
        void close();
    }
}
