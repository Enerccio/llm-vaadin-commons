package com.github.enerccio.llm.commons.domain.service.gpu;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/**
 * The client of gpu-control's {@code /gpu/lease}: one WebSocket per GPU, JSON text messages ({@code acquire}, {@code release}; the answers
 * {@code queued}, {@code granted}, {@code failed}, {@code release_requested}, {@code error}). gpu-control pings every 20 seconds and the
 * Java client answers by itself; a connection that hears nothing for {@link #SILENCE} is taken as lost. An acquire that is cancelled closes
 * its connection (the answers name no request: the next acquire gets a connection of its own).
 */
public final class WebSocketCardLeaseClient implements CardLeaseClient {

    private static final Logger log = LoggerFactory.getLogger(WebSocketCardLeaseClient.class);
    private static final Gson GSON = new Gson();

    /** How long a connection may be silent (no ping, no message) before it is taken as lost. */
    static final Duration SILENCE = Duration.ofSeconds(90);
    private static final long POLL_MILLIS = 200;
    private static final int SEND_SECONDS = 10;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    /** Checks the silence of every connection; one thread for all clients, made on the first connection. */
    private static final class Watchdog {
        static final ScheduledExecutorService INSTANCE = Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().daemon().name("gpu-lease-watchdog").factory());
    }

    @Override
    public Connection connect(CardArbiterEndpoint endpoint, Listener listener) throws GpuException {
        URI uri;
        try {
            uri = endpoint.leaseUri();
        } catch (IllegalArgumentException e) {
            throw new GpuException(e.getMessage(), e);
        }
        Lease lease = new Lease(endpoint, listener);
        WebSocket.Builder builder = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10));
        if (endpoint.token() != null && !endpoint.token().isBlank()) {
            builder.header("X-Control-Token", endpoint.token());
        }
        try {
            builder.buildAsync(uri, lease).get(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw GpuException.cancelled();
        } catch (ExecutionException | TimeoutException e) {
            Throwable cause = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
            while (cause.getCause() != null && !(cause instanceof WebSocketHandshakeException)) {
                cause = cause.getCause();
            }
            if (cause instanceof WebSocketHandshakeException handshake) {
                int status = handshake.getResponse().statusCode();
                throw new GpuException("The card arbiter at " + uri + " refused the connection (HTTP " + status
                        + (status == 401 ? ": check the token" : "") + ")", cause);
            }
            throw new GpuException("The card arbiter at " + uri + " can't be reached: "
                    + (cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage()), cause);
        }
        ScheduledFuture<?> watch = Watchdog.INSTANCE.scheduleWithFixedDelay(lease::checkSilence, 15, 15, TimeUnit.SECONDS);
        lease.watch = watch;
        if (lease.closed.get()) {
            // it closed before its watch was known: nothing else ends the watch
            watch.cancel(false);
        }
        log.info("Connected to the card arbiter at {}", uri);
        return lease;
    }

    private static final class Lease implements Connection, WebSocket.Listener {

        private final CardArbiterEndpoint endpoint;
        private final Listener listener;
        private final Object sendLock = new Object();
        private final AtomicBoolean closed = new AtomicBoolean();
        private final StringBuilder partial = new StringBuilder();
        private volatile WebSocket socket;
        private volatile long lastSeen = System.nanoTime();
        /** The answer to the running acquire: granted completes it, failed fails it. */
        private volatile CompletableFuture<JsonObject> pending;
        private volatile ScheduledFuture<?> watch;

        Lease(CardArbiterEndpoint endpoint, Listener listener) {
            this.endpoint = endpoint;
            this.listener = listener;
        }

        @Override
        public CardArbiterEndpoint endpoint() {
            return endpoint;
        }

        @Override
        public void acquire(String lockName, CardNeed need, BooleanSupplier cancelled) throws GpuException {
            CompletableFuture<JsonObject> answer = new CompletableFuture<>();
            pending = answer;
            JsonObject message = new JsonObject();
            message.addProperty("type", "acquire");
            message.addProperty("owner", endpoint.owner());
            message.addProperty("lock", lockName);
            message.add("models", GSON.toJsonTree(need.models()));
            message.add("containers", GSON.toJsonTree(need.containers()));
            try {
                send(message);
            } catch (GpuException e) {
                if (e.isCancelled()) {
                    // interrupted while it was sent: the arbiter may have it
                    giveUp();
                    Thread.currentThread().interrupt();
                }
                throw e;
            }
            while (true) {
                try {
                    JsonObject granted = answer.get(POLL_MILLIS, TimeUnit.MILLISECONDS);
                    log.info("The card arbiter granted the card for \"{}\" (unloaded {}, stopped {}, started {}, loaded {})", lockName,
                            list(granted, "unloaded"), list(granted, "stopped"), list(granted, "started"), list(granted, "loaded"));
                    return;
                } catch (TimeoutException e) {
                    if (cancelled != null && cancelled.getAsBoolean()) {
                        giveUp();
                        throw GpuException.cancelled();
                    }
                } catch (InterruptedException e) {
                    giveUp();
                    Thread.currentThread().interrupt();
                    throw GpuException.cancelled();
                } catch (ExecutionException e) {
                    throw e.getCause() instanceof GpuException gpu ? gpu : new GpuException(String.valueOf(e.getCause()), e.getCause());
                }
            }
        }

        /**
         * The acquire is given up: the connection is closed, which gives up the place (or the card, granted meanwhile). The messages name no
         * request, so an answer to this acquire that is still on its way must not meet the next one: that one connects again.
         */
        private void giveUp() {
            pending = null;
            // clears an interrupt of the thread for the close, the caller sets it again
            Thread.interrupted();
            close();
        }

        private static String list(JsonObject message, String name) {
            JsonElement value = message.get(name);
            return value instanceof JsonArray array && !array.isEmpty() ? array.toString() : "nothing";
        }

        @Override
        public void release() {
            if (!isOpen()) {
                return;
            }
            JsonObject message = new JsonObject();
            message.addProperty("type", "release");
            try {
                send(message);
            } catch (GpuException e) {
                log.warn("Giving the card back failed (the connection is closed, which frees it too): {}", e.getMessage());
            }
        }

        @Override
        public boolean isOpen() {
            return !closed.get() && socket != null;
        }

        @Override
        public void close() {
            WebSocket ws = socket;
            if (ws != null && !closed.get()) {
                try {
                    ws.sendClose(WebSocket.NORMAL_CLOSURE, "").get(SEND_SECONDS, TimeUnit.SECONDS);
                } catch (Exception e) {
                    log.debug("Closing the lease connection: {}", e.toString());
                }
                ws.abort();
            }
            gone("closed by the application");
        }

        private void send(JsonObject message) throws GpuException {
            WebSocket ws = socket;
            if (ws == null || closed.get()) {
                throw new GpuException("The connection to the card arbiter is closed");
            }
            synchronized (sendLock) {
                try {
                    ws.sendText(message.toString(), true).get(SEND_SECONDS, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw GpuException.cancelled();
                } catch (ExecutionException | TimeoutException e) {
                    ws.abort();
                    gone("sending failed: " + e.getMessage());
                    throw new GpuException("The connection to the card arbiter failed: " + e.getMessage(), e);
                }
            }
        }

        void checkSilence() {
            if (closed.get()) {
                return;
            }
            if (System.nanoTime() - lastSeen > SILENCE.toNanos()) {
                log.warn("The card arbiter at {} was silent for {} s, the connection is taken as lost", endpoint.url(), SILENCE.toSeconds());
                WebSocket ws = socket;
                if (ws != null) {
                    ws.abort();
                }
                gone("silent");
            }
        }

        /** The connection is over: the running acquire fails, the listener hears it once. */
        private void gone(String why) {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            ScheduledFuture<?> scheduled = watch;
            if (scheduled != null) {
                scheduled.cancel(false);
            }
            CompletableFuture<JsonObject> answer = pending;
            if (answer != null) {
                answer.completeExceptionally(new GpuException("The connection to the card arbiter closed (" + why + ")"));
            }
            log.info("The connection to the card arbiter at {} is over: {}", endpoint.url(), why);
            try {
                listener.closed(this);
            } catch (RuntimeException e) {
                log.warn("A listener of the card lease failed: {}", e.getMessage(), e);
            }
        }

        // --- WebSocket.Listener ---

        @Override
        public void onOpen(WebSocket webSocket) {
            socket = webSocket;
            lastSeen = System.nanoTime();
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            lastSeen = System.nanoTime();
            partial.append(data);
            if (last) {
                String text = partial.toString();
                partial.setLength(0);
                try {
                    handle(text);
                } catch (RuntimeException e) {
                    log.warn("A message of the card arbiter could not be handled ({}): {}", text, e.getMessage(), e);
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onPing(WebSocket webSocket, ByteBuffer message) {
            // the client answers with a pong by itself
            lastSeen = System.nanoTime();
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
            lastSeen = System.nanoTime();
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket webSocket, ByteBuffer data, boolean last) {
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            gone("the arbiter closed it (" + statusCode + (reason == null || reason.isBlank() ? "" : ", " + reason) + ")");
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            gone(String.valueOf(error.getMessage()));
        }

        private void handle(String text) {
            JsonObject message = JsonParser.parseString(text).getAsJsonObject();
            String type = string(message, "type");
            CompletableFuture<JsonObject> answer = pending;
            switch (type == null ? "" : type) {
                case "queued" -> listener.waiting(this, message.has("position") ? message.get("position").getAsInt() : 0,
                        string(message, "holder"));
                case "granted" -> {
                    if (answer != null) {
                        pending = null;
                        answer.complete(message);
                    }
                }
                case "failed" -> {
                    if (answer != null) {
                        pending = null;
                        answer.completeExceptionally(new GpuException("The card arbiter could not switch the card: " + string(message, "error")));
                    }
                }
                case "error" -> {
                    log.warn("The card arbiter refused a message: {}", string(message, "error"));
                    if (answer != null) {
                        pending = null;
                        answer.completeExceptionally(new GpuException("The card arbiter refused the request: " + string(message, "error")));
                    }
                }
                case "release_requested" -> listener.releaseRequested(this, string(message, "by"));
                default -> log.debug("An unknown message of the card arbiter: {}", text);
            }
        }

        private static String string(JsonObject message, String name) {
            JsonElement value = message.get(name);
            return value == null || value.isJsonNull() ? null : value.getAsString();
        }
    }
}
