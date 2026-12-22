package com.github.enerccio.llm.commons.domain.webhook;

import com.github.enerccio.llm.commons.domain.security.OutboundAddressGuard;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.github.enerccio.llm.commons.domain.service.WebhookService.Outgoing;
import org.apache.commons.lang3.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

/**
 * The HTTP side of the webhooks: checks an address, makes a secret, signs a body and posts it. No database, no user:
 * {@code WebhookService} decides what is sent. The URL is never written to the log or into an answer (it may hold a token).
 */
public class WebhookSender {

    /** The longest address taken. */
    public static final int MAX_URL_LENGTH = 2000;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final String HMAC = "HmacSHA256";
    // one answer for a local address and a name that does not resolve: it says nothing about the internal names
    public static final String ONLY_PUBLIC = "Only addresses on the internet are called: this one is on the machine of the server,"
            + " in a private network or can not be found";

    private final SecureRandom random = new SecureRandom();

    // a redirect would send the event somewhere the user did not type
    private final HttpClient localClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(CONNECT_TIMEOUT).build();

    private OutboundAddressGuard guard = OutboundAddressGuard.DEFAULT;

    // the host is looked up once, when the connection opens, and the checked address is the one it connects to
    private HttpClient publicClient = publicClient(guard);

    private static HttpClient publicClient(OutboundAddressGuard guard) {
        return guard.publicOnly(HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(CONNECT_TIMEOUT))
                .build();
    }

    /** The guard that says which addresses are public, for the check and the calls ({@link OutboundAddressGuard#DEFAULT} when not set). */
    public void setAddressGuard(OutboundAddressGuard guard) {
        this.guard = guard == null ? OutboundAddressGuard.DEFAULT : guard;
        this.publicClient = publicClient(this.guard);
    }

    /** What an attempt got: the status of the answer ({@code null}: none) and why it failed ({@code null}: it did not). */
    public record Answer(Integer status, String error) {

        public boolean delivered() {
            return error == null && status != null && status / 100 == 2;
        }
    }

    /**
     * The name of a header of the deliveries: {@code X-<Id>-<name>}, the application's id with a capital first letter
     * ({@code X-Nomd-Signature} for the id {@code nomd}).
     */
    public static String header(String name) {
        return "X-" + StringUtils.capitalize(BuildInfo.current().getId()) + "-" + name;
    }

    /** What is wrong with the address itself (scheme, host, length), {@code null} when nothing. */
    public static String checkSyntax(String url) {
        if (StringUtils.isBlank(url)) {
            return "The URL is empty";
        }
        if (url.strip().length() > MAX_URL_LENGTH) {
            return "The URL is longer than " + MAX_URL_LENGTH + " characters";
        }
        try {
            URI uri = URI.create(url.strip());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) {
                return "Only http and https URLs are called";
            }
            if (StringUtils.isBlank(uri.getHost())) {
                return "The URL has no host";
            }
            return null;
        } catch (IllegalArgumentException e) {
            return "The URL is not valid";
        }
    }

    /**
     * What is wrong with calling the address without the permission for local addresses, {@code null} when nothing. It
     * looks the host up (the network: never inside a transaction), with {@link OutboundAddressGuard#DEFAULT}.
     */
    public static String checkPublic(String url) {
        return checkPublic(url, OutboundAddressGuard.DEFAULT);
    }

    /** As {@link #checkPublic(String)}, with this sender's guard ({@link #setAddressGuard}). */
    public String checkPublicAddress(String url) {
        return checkPublic(url, guard);
    }

    private static String checkPublic(String url, OutboundAddressGuard guard) {
        String problem = checkSyntax(url);
        if (problem != null) {
            return problem;
        }
        try {
            guard.resolvePublic(URI.create(url.strip()).getHost());
            return null;
        } catch (OutboundAddressGuard.RefusedAddressException e) {
            return ONLY_PUBLIC;
        }
    }

    /** A new secret: 32 random bytes, base64url without padding. The HMAC's key is its UTF-8 bytes. */
    public String newSecret() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** The signature header's value: {@code sha256=<hex HMAC-SHA256(secret, timestamp + "." + body)>}. */
    public static String sign(String secret, long timestamp, String body) {
        try {
            Mac mac = Mac.getInstance(HMAC);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC));
            byte[] digest = mac.doFinal((timestamp + "." + body).getBytes(StandardCharsets.UTF_8));
            return "sha256=" + HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    /** Posts the body, signed at the time (epoch seconds). */
    public Answer send(Outgoing outgoing, long timestamp) {
        String problem = checkSyntax(outgoing.url());
        if (problem != null) {
            return new Answer(null, problem);
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(outgoing.url().strip()))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("User-Agent", BuildInfo.current().getId() + "-webhooks")
                    .header(header("Event"), outgoing.type())
                    .header(header("Delivery"), outgoing.eventId())
                    .header(header("Timestamp"), Long.toString(timestamp))
                    .header(header("Signature"), sign(outgoing.secret(), timestamp, outgoing.body()))
                    .POST(HttpRequest.BodyPublishers.ofString(outgoing.body(), StandardCharsets.UTF_8))
                    .build();
            HttpResponse<Void> response = (outgoing.local() ? localClient : publicClient)
                    .send(request, HttpResponse.BodyHandlers.discarding());
            int status = response.statusCode();
            return new Answer(status, status / 100 == 2 ? null : "The receiver answered " + status);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Answer(null, "Interrupted");
        } catch (Exception e) {
            if (OutboundAddressGuard.refusal(e) != null) {
                return new Answer(null, ONLY_PUBLIC);
            }
            // the message of a connection error can hold the host, never the path
            return new Answer(null, "The receiver could not be reached: " + e.getClass().getSimpleName());
        }
    }
}
