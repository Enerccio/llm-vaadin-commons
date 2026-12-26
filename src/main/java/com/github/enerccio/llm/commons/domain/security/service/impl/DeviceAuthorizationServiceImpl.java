package com.github.enerccio.llm.commons.domain.security.service.impl;

import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.DeviceAuthorizationService;
import com.github.enerccio.llm.commons.protocol.auth.AuthProtocol;
import com.github.enerccio.llm.commons.protocol.auth.DeviceAuthorization;
import com.github.enerccio.llm.commons.utils.AppClock;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** {@link DeviceAuthorizationService} in memory. */
public class DeviceAuthorizationServiceImpl implements DeviceAuthorizationService {

    /** No vowels (no words), no look-alikes (RFC 8628, 6.1). */
    static final String USER_CODE_ALPHABET = "BCDFGHJKLMNPQRSTVWXZ";
    static final int MAX_WAITING = 200;
    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private ApiAccessService apiAccessService;

    /** Counts the devices: several may come in one millisecond. */
    private static final AtomicLong NUMBERS = new AtomicLong();

    private static final class Pending {
        final long number = NUMBERS.incrementAndGet();
        final String deviceCode;
        final String userCode;
        final String clientId;
        final String clientName;
        final long expires;
        volatile long lastPoll;
        volatile ApiKeyService.Issued issued;
        volatile boolean denied;
        /** The pairing offer the device came with, null for none. */
        volatile String offer;

        Pending(String deviceCode, String userCode, String clientId, String clientName, long expires) {
            this.deviceCode = deviceCode;
            this.userCode = userCode;
            this.clientId = clientId;
            this.clientName = clientName;
            this.expires = expires;
        }
    }

    private final Map<String, Pending> byDeviceCode = new ConcurrentHashMap<>();
    private final Map<String, Pending> byUserCode = new ConcurrentHashMap<>();
    /** The pairing offers shown: the secret → when it expires. */
    private final Map<String, Long> offers = new ConcurrentHashMap<>();

    @Override
    public String createOffer() {
        long now = now();
        offers.values().removeIf(expires -> expires <= now);
        if (offers.size() >= MAX_WAITING) {
            throw new IllegalStateException("Too many offers are open");
        }
        byte[] secret = new byte[20];
        RANDOM.nextBytes(secret);
        String offer = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        offers.put(offer, now + EXPIRES_SECONDS * 1000);
        return offer;
    }

    @Override
    public Request waitingForOffer(String offer) {
        if (offer == null) {
            return null;
        }
        return byDeviceCode.values().stream().filter(p -> offer.equals(p.offer))
                .map(p -> waiting(p.userCode)).filter(java.util.Objects::nonNull).findFirst()
                .map(p -> new Request(display(p.userCode), p.clientId, p.clientName)).orElse(null);
    }

    @Override
    public void forgetOffer(String offer) {
        if (offer != null) {
            offers.remove(offer);
            byDeviceCode.values().stream().filter(p -> offer.equals(p.offer)).toList().forEach(p -> p.offer = null);
        }
    }

    @Override
    public DeviceAuthorization start(String clientId, String clientName, String baseUrl, String offer) throws Exception {
        if (!apiAccessService.get().oauth()) {
            throw new IllegalStateException("OAuth is turned off");
        }
        if (StringUtils.isBlank(clientId)) {
            throw new IllegalArgumentException("client_id is missing");
        }
        forgetExpired();
        if (StringUtils.isNotBlank(offer)) {
            Long expires = offers.get(offer);
            if (expires == null || expires <= now()) {
                throw new IllegalArgumentException("The pairing offer is not valid any more: show the QR code again");
            }
        }
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        String deviceCode = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        String userCode;
        do {
            userCode = userCode();
        } while (byUserCode.containsKey(userCode));
        String id = StringUtils.abbreviate(clientId.strip(), 100);
        String name = StringUtils.abbreviate(StringUtils.defaultIfBlank(StringUtils.strip(clientName), id), 100);
        Pending pending = new Pending(deviceCode, userCode, id, name, now() + EXPIRES_SECONDS * 1000);
        pending.offer = StringUtils.isBlank(offer) ? null : offer;
        synchronized (this) {
            makeRoom();
            byDeviceCode.put(deviceCode, pending);
            byUserCode.put(userCode, pending);
        }
        String page = AuthProtocol.verificationUri(baseUrl);
        return new DeviceAuthorization(deviceCode, display(userCode), page,
                page + "=" + URLEncoder.encode(display(userCode), StandardCharsets.UTF_8), EXPIRES_SECONDS, INTERVAL_SECONDS);
    }

    @Override
    public Request find(String userCode) {
        Pending pending = waiting(userCode);
        return pending == null ? null : new Request(display(pending.userCode), pending.clientId, pending.clientName);
    }

    @Override
    public void approve(String userCode) throws Exception {
        Pending pending = waiting(userCode);
        if (pending == null) {
            throw new IllegalArgumentException("No device waits for this code");
        }
        pending.issued = apiKeyService.issueDevice(pending.clientName, pending.clientId);
    }

    @Override
    public void deny(String userCode) {
        Pending pending = waiting(userCode);
        if (pending != null) {
            pending.denied = true;
        }
    }

    @Override
    public Poll poll(String deviceCode) {
        Pending pending = deviceCode == null ? null : byDeviceCode.get(deviceCode);
        if (pending == null) {
            return new Poll(null, "invalid_grant");
        }
        long now = now();
        if (pending.expires <= now) {
            forget(pending);
            return new Poll(null, "expired_token");
        }
        if (pending.denied) {
            forget(pending);
            return new Poll(null, "access_denied");
        }
        if (pending.issued != null) {
            forget(pending);
            return new Poll(pending.issued, null);
        }
        long last = pending.lastPoll;
        pending.lastPoll = now;
        // a little slack: a device that polls on the dot of the interval is not too fast
        return new Poll(null, last != 0 && now - last < INTERVAL_SECONDS * 1000 - 500 ? "slow_down" : "authorization_pending");
    }

    private Pending waiting(String userCode) {
        Pending pending = userCode == null ? null : byUserCode.get(normalized(userCode));
        if (pending == null || pending.expires <= now() || pending.denied || pending.issued != null) {
            return null;
        }
        return pending;
    }

    private void forget(Pending pending) {
        byDeviceCode.remove(pending.deviceCode);
        byUserCode.remove(pending.userCode);
    }

    /**
     * Keeps the waiting devices under {@link #MAX_WAITING}: while there is no room the one that waited longest is forgotten, so
     * devices nobody approves cannot keep a new one out. First those nobody answered that came without a pairing offer, then those
     * with one, last the approved ones that did not fetch their tokens yet.
     */
    private void makeRoom() {
        while (byDeviceCode.size() >= MAX_WAITING) {
            byDeviceCode.values().stream()
                    .min(Comparator.<Pending>comparingInt(p -> p.issued != null ? 2 : p.offer != null && !p.denied ? 1 : 0)
                            .thenComparingLong(p -> p.number))
                    .ifPresent(this::forget);
        }
    }

    private void forgetExpired() {
        long now = now();
        byDeviceCode.values().stream().filter(p -> p.expires <= now).toList().forEach(this::forget);
    }

    private static String userCode() {
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(USER_CODE_ALPHABET.charAt(RANDOM.nextInt(USER_CODE_ALPHABET.length())));
        }
        return sb.toString();
    }

    /** The code as typed: upper case, without the dash and spaces. */
    static String normalized(String userCode) {
        return userCode.replaceAll("[^A-Za-z]", "").toUpperCase(Locale.ROOT);
    }

    static String display(String code) {
        return code.length() == 8 ? code.substring(0, 4) + "-" + code.substring(4) : code;
    }

    private static long now() {
        return AppClock.now().getTime();
    }
}
