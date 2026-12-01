package com.github.enerccio.llm.commons.protocol.auth;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * What a screen of the server shows as a QR code to pair a device without a code to type: {@code <scheme>://pair?server=<base
 * URL>&offer=<secret>}, the scheme being the application's id. The device's camera opens it in the client; the client asks for
 * codes ({@link AuthProtocol#DEVICE_AUTHORIZATION}) with the offer as {@link AuthProtocol#PAIRING_OFFER}, the screen that showed it
 * finds the device and the user approves it there, and the client polls for its tokens as always.
 *
 * @param scheme the application's id, lower case ({@code [a-z][a-z0-9+.-]*})
 * @param server the URL the device reaches the server at, without a slash at the end
 * @param offer  the secret of the offer
 */
public record PairingLink(String scheme, String server, String offer) {

    /** The host part of the link. */
    public static final String HOST = "pair";

    private static final Pattern SCHEME = Pattern.compile("[a-z][a-z0-9+.-]*");

    public PairingLink {
        if (scheme == null || !SCHEME.matcher(scheme).matches()) {
            throw new IllegalArgumentException("Not a scheme: " + scheme);
        }
        if (server == null || server.isBlank() || offer == null || offer.isBlank()) {
            throw new IllegalArgumentException("The server and the offer are needed");
        }
    }

    /** The scheme of an application id: lower case, anything but letters, digits, {@code + - .} left out. */
    public static String schemeOf(String applicationId) {
        String scheme = applicationId == null ? "" : applicationId.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9+.-]", "");
        return scheme.isEmpty() || !Character.isLetter(scheme.charAt(0)) ? "app" + scheme : scheme;
    }

    /** The text of the link. */
    @Override
    public String toString() {
        return scheme + "://" + HOST + "?server=" + URLEncoder.encode(server, StandardCharsets.UTF_8) + "&offer="
                + URLEncoder.encode(offer, StandardCharsets.UTF_8);
    }

    /**
     * The link of a text, null when it is not one (another host, no server or offer, not a URI).
     *
     * @param scheme the scheme it must have, null for any
     */
    public static PairingLink parse(String text, String scheme) {
        if (text == null) {
            return null;
        }
        try {
            URI uri = new URI(text.strip());
            if (uri.getScheme() == null || !HOST.equals(uri.getHost()) && !HOST.equals(uri.getAuthority())
                    || scheme != null && !scheme.equalsIgnoreCase(uri.getScheme())) {
                return null;
            }
            Map<String, String> query = new HashMap<>();
            String raw = uri.getRawQuery();
            if (raw != null) {
                for (String pair : raw.split("&")) {
                    int eq = pair.indexOf('=');
                    if (eq > 0) {
                        query.putIfAbsent(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                                URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
                    }
                }
            }
            return new PairingLink(uri.getScheme().toLowerCase(Locale.ROOT), query.get("server"), query.get("offer"));
        } catch (Exception e) {
            return null;
        }
    }
}
