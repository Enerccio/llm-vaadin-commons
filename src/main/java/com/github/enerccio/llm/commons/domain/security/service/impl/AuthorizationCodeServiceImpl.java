package com.github.enerccio.llm.commons.domain.security.service.impl;

import com.github.enerccio.llm.commons.bound.ApiRequestAttributes;
import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.AuthorizationCodeService;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.utils.AppClock;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/** {@link AuthorizationCodeService} in memory; the ids of clients carry their registration. */
public class AuthorizationCodeServiceImpl implements AuthorizationCodeService {

    /** The prefix of the ids of clients: the version of their encoding. */
    static final String CLIENT_PREFIX = "c1.";
    static final int MAX_WAITING = 200;
    /** Schemes a browser runs or shows itself: never a redirect URI. */
    static final Set<String> FORBIDDEN_SCHEMES = Set.of("javascript", "data", "file", "vbscript", "about", "blob", "filesystem",
            "view-source", "ftp", "ws", "wss", "chrome", "chrome-extension", "resource", "mailto", "tel");
    private static final Pattern VERIFIER = Pattern.compile("[A-Za-z0-9._~-]{43,128}");
    private static final Pattern CHALLENGE = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private ApiAccessService apiAccessService;

    @Autowired
    private UserService userService;

    @Autowired
    private User currentUser;

    private record Pending(String id, Client client, String redirectUri, String state, String challenge, String issuer, long expires,
                           long number) {
    }

    private record Code(Client client, String redirectUri, String challenge, String login, long expires) {
    }

    /** Counts the requests: several may come in one millisecond. */
    private final AtomicLong numbers = new AtomicLong();
    private final Map<String, Pending> requests = new ConcurrentHashMap<>();
    private final Map<String, Code> codes = new ConcurrentHashMap<>();

    @Override
    public Client register(String name, List<String> redirectUris) {
        if (redirectUris == null || redirectUris.isEmpty()) {
            throw new IllegalArgumentException("redirect_uris is missing");
        }
        if (redirectUris.size() > ClientIds.MAX_REDIRECT_URIS) {
            throw new IllegalArgumentException("At most " + ClientIds.MAX_REDIRECT_URIS + " redirect_uris");
        }
        List<String> uris = new ArrayList<>();
        for (String uri : redirectUris) {
            uris.add(checkRedirectUri(uri));
        }
        String clientName = StringUtils.abbreviate(StringUtils.defaultIfBlank(StringUtils.strip(name), hostOf(uris.getFirst())),
                ClientIds.MAX_NAME_LENGTH);
        JsonObject json = new JsonObject();
        json.addProperty("n", clientName);
        JsonArray array = new JsonArray();
        uris.forEach(array::add);
        json.add("r", array);
        String id = CLIENT_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(json.toString().getBytes(StandardCharsets.UTF_8));
        return new Client(id, clientName, List.copyOf(uris));
    }

    @Override
    public Client client(String clientId) {
        if (clientId == null || !clientId.startsWith(CLIENT_PREFIX) || clientId.length() > 20_000) {
            return null;
        }
        try {
            String text = new String(Base64.getUrlDecoder().decode(clientId.substring(CLIENT_PREFIX.length())), StandardCharsets.UTF_8);
            JsonObject json = JsonParser.parseString(text).getAsJsonObject();
            List<String> uris = new ArrayList<>();
            for (JsonElement uri : json.getAsJsonArray("r")) {
                uris.add(uri.getAsString());
            }
            Client client = register(json.get("n").getAsString(), uris);
            // only what register itself wrote: the same text again
            return client.clientId().equals(clientId) ? client : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public Started start(String issuer, String clientId, String redirectUri, String responseType, String state, String codeChallenge,
                         String codeChallengeMethod) throws Exception {
        if (!apiAccessService.get().oauth()) {
            throw new IllegalStateException("The login of clients is turned off on this server");
        }
        Client client = client(clientId);
        if (client == null) {
            throw new IllegalArgumentException("Unknown client_id: register the client again");
        }
        String target = registeredUri(client, redirectUri);
        if (target == null) {
            throw new IllegalArgumentException("The redirect_uri is not one the client registered");
        }
        // the id of a client carries its own registration, so anybody can make one for any address: before the user has seen the
        // request, the browser is sent nowhere
        if (!"code".equals(responseType)) {
            throw new IllegalArgumentException("Only response_type=code is supported");
        }
        if (!"S256".equals(codeChallengeMethod) || codeChallenge == null || !CHALLENGE.matcher(codeChallenge).matches()) {
            throw new IllegalArgumentException("PKCE with code_challenge_method=S256 is required");
        }
        forgetExpired();
        String id = secret();
        synchronized (requests) {
            // no room: the request that waited longest goes, so requests nobody answers cannot keep a new login out
            while (requests.size() >= MAX_WAITING) {
                requests.values().stream().min(Comparator.comparingLong(Pending::number)).ifPresent(p -> requests.remove(p.id()));
            }
            requests.put(id, new Pending(id, client, target, state, codeChallenge, issuer, now() + REQUEST_SECONDS * 1000,
                    numbers.incrementAndGet()));
        }
        return new Started(id, null);
    }

    @Override
    public Request find(String requestId) {
        Pending pending = waiting(requestId);
        return pending == null ? null : new Request(pending.id(), pending.client().name(), pending.redirectUri());
    }

    @Override
    public String approve(String requestId) throws Exception {
        Pending pending = waiting(requestId);
        if (pending == null) {
            throw new IllegalArgumentException("No login waits with this link: start again in the application");
        }
        if (currentUser == null || currentUser.getId() == null) {
            throw new SecurityException("Nobody is logged in");
        }
        if (!apiKeyService.mayUseApi(currentUser)) {
            throw new SecurityException("This user may not use the API: an administrator allows it");
        }
        requests.remove(pending.id());
        forgetExpired();
        if (codes.size() >= MAX_WAITING) {
            throw new IllegalStateException("Too many logins are waiting: try again in a few minutes");
        }
        String code = secret();
        codes.put(code, new Code(pending.client(), pending.redirectUri(), pending.challenge(), currentUser.getLogin(),
                now() + CODE_SECONDS * 1000));
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("code", code);
        parameters.put("state", pending.state());
        parameters.put("iss", pending.issuer());
        return withQuery(pending.redirectUri(), parameters);
    }

    @Override
    public String deny(String requestId) {
        Pending pending = waiting(requestId);
        if (pending == null) {
            return null;
        }
        requests.remove(pending.id());
        return errorRedirect(pending.redirectUri(), "access_denied", "The user did not allow the client", pending.state(),
                pending.issuer());
    }

    @Override
    public ApiKeyService.Issued exchange(String code, String clientId, String redirectUri, String codeVerifier) throws Exception {
        Code granted = code == null ? null : codes.remove(code);
        if (granted == null || granted.expires() <= now() || !granted.client().clientId().equals(clientId)) {
            return null;
        }
        if (redirectUri != null && !redirectUri.equals(granted.redirectUri())) {
            return null;
        }
        if (codeVerifier == null || !VERIFIER.matcher(codeVerifier).matches() || !challengeOf(codeVerifier).equals(granted.challenge())) {
            return null;
        }
        User user = userService.findByName(granted.login());
        if (user == null) {
            return null;
        }
        try (ApiRequestAttributes attributes = new ApiRequestAttributes(user, new SessionPoint());
             InRequestScope _ = new InRequestScope(attributes)) {
            return apiKeyService.issueDevice(granted.client().name(), "oauth:" + StringUtils.left(sha256(clientId), 16));
        }
    }

    // --- helpers ---

    /**
     * The redirect URI as registered: absolute, without a fragment and without a user before the host; {@code https}, {@code http} only on the loopback address
     * (RFC 8252, 7.3), or a scheme of the client's own (RFC 8252, 7.1) that is not one a browser runs.
     *
     * @throws IllegalArgumentException when it is not one a client may have
     */
    static String checkRedirectUri(String uri) {
        if (StringUtils.isBlank(uri) || uri.length() > ClientIds.MAX_URI_LENGTH) {
            throw new IllegalArgumentException("A redirect URI is empty or too long");
        }
        URI parsed;
        try {
            parsed = new URI(uri.strip());
        } catch (URISyntaxException e) {
            throw new IllegalArgumentException("Not a URI: " + uri);
        }
        String scheme = parsed.getScheme() == null ? null : parsed.getScheme().toLowerCase(Locale.ROOT);
        if (scheme == null || parsed.getFragment() != null) {
            throw new IllegalArgumentException("A redirect URI is absolute and has no fragment: " + uri);
        }
        if (parsed.getRawUserInfo() != null || StringUtils.contains(parsed.getRawAuthority(), '@')) {
            // https://known.example@other.example/ goes to other.example and reads as known.example
            throw new IllegalArgumentException("A redirect URI has no user before its host: " + uri);
        }
        if (scheme.equals("https")) {
            if (parsed.getHost() == null) {
                throw new IllegalArgumentException("No host: " + uri);
            }
        } else if (scheme.equals("http")) {
            if (!isLoopback(parsed.getHost())) {
                throw new IllegalArgumentException("http only on the loopback address (127.0.0.1, localhost): " + uri);
            }
        } else if (FORBIDDEN_SCHEMES.contains(scheme)) {
            throw new IllegalArgumentException("Not a redirect URI: " + uri);
        }
        return uri.strip();
    }

    /** The registered redirect URI the request names, null when none: the same text, or on the loopback address any port. */
    static String registeredUri(Client client, String redirectUri) {
        if (StringUtils.isBlank(redirectUri)) {
            return client.redirectUris().size() == 1 ? client.redirectUris().getFirst() : null;
        }
        for (String registered : client.redirectUris()) {
            if (registered.equals(redirectUri) || sameLoopbackUri(registered, redirectUri)) {
                return redirectUri;
            }
        }
        return null;
    }

    private static boolean sameLoopbackUri(String registered, String asked) {
        try {
            URI a = new URI(registered);
            URI b = new URI(asked);
            return "http".equalsIgnoreCase(a.getScheme()) && "http".equalsIgnoreCase(b.getScheme()) && isLoopback(a.getHost())
                    && b.getRawUserInfo() == null
                    && StringUtils.equalsIgnoreCase(a.getHost(), b.getHost()) && StringUtils.equals(a.getRawPath(), b.getRawPath())
                    && StringUtils.equals(a.getRawQuery(), b.getRawQuery()) && b.getFragment() == null;
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static boolean isLoopback(String host) {
        return host != null && (host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1") || host.equals("[::1]"));
    }

    private static String hostOf(String uri) {
        URI parsed = URI.create(uri);
        return parsed.getHost() != null ? parsed.getHost() : parsed.getScheme();
    }

    static String challengeOf(String verifier) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String errorRedirect(String redirectUri, String error, String description, String state, String issuer) {
        Map<String, String> parameters = new LinkedHashMap<>();
        parameters.put("error", error);
        parameters.put("error_description", description);
        parameters.put("state", state);
        parameters.put("iss", issuer);
        return withQuery(redirectUri, parameters);
    }

    /** The URI with the parameters added to its query (the null ones left out). */
    static String withQuery(String uri, Map<String, String> parameters) {
        StringBuilder sb = new StringBuilder(uri);
        boolean first = !uri.contains("?");
        for (Map.Entry<String, String> parameter : parameters.entrySet()) {
            if (parameter.getValue() == null) {
                continue;
            }
            sb.append(first ? '?' : '&').append(parameter.getKey()).append('=')
                    .append(URLEncoder.encode(parameter.getValue(), StandardCharsets.UTF_8));
            first = false;
        }
        return sb.toString();
    }

    private Pending waiting(String requestId) {
        Pending pending = requestId == null ? null : requests.get(requestId);
        return pending == null || pending.expires() <= now() ? null : pending;
    }

    private void forgetExpired() {
        long now = now();
        requests.values().removeIf(p -> p.expires() <= now);
        codes.values().removeIf(c -> c.expires() <= now);
    }

    private static String secret() {
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
    }

    private static long now() {
        return AppClock.now().getTime();
    }
}
