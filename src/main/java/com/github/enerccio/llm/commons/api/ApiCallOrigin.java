package com.github.enerccio.llm.commons.api;

import org.apache.commons.lang3.StringUtils;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/**
 * Where an HTTP call of the API came from, as far as its headers tell: what a call without credentials is judged by when
 * {@link ApiConfiguration#isNoAuth() no auth} is on. A page of another site that a browser on the same machine shows can send calls
 * to the server, and a name the page's owner points at the machine reaches it under that name; neither may act as the local user.
 * {@link #isOwn} is true for a call that is neither.
 *
 * @param origin      the {@code Origin} header, null when there is none (what is not a browser sends none)
 * @param host        the {@code Host} header, null when there is none
 * @param fetchSite   the {@code Sec-Fetch-Site} header, null when there is none
 * @param localSocket whether the call arrived on the server's local socket ({@link ApiConfiguration#isLocalSocket})
 */
public record ApiCallOrigin(String origin, String host, String fetchSite, boolean localSocket) {

    /** A call made inside the server, without HTTP: nothing to judge. */
    public static final ApiCallOrigin INTERNAL = new ApiCallOrigin(null, null, null, true);

    /**
     * Whether the call is one of the server's own page or of a program, sent to the server under one of its own names:
     * <ul>
     * <li>a call on the local socket always (no web page reaches it);</li>
     * <li>the {@code Host} is a loopback name ({@code localhost}, a name under {@code .localhost}), an IP address (a name somebody
     * else points at the machine is never one) or the host of {@link ApiConfiguration#getPublicUrl()}; a call without the header
     * is not judged by it;</li>
     * <li>an {@code Origin}, when sent, is the server's own: its host and port are those of the {@code Host}, or it is the origin
     * of the public URL;</li>
     * <li>{@code Sec-Fetch-Site}, when sent, is {@code same-origin} or {@code none}.</li>
     * </ul>
     */
    public boolean isOwn(ApiConfiguration configuration) {
        if (localSocket) {
            return true;
        }
        URI publicUrl = uri(configuration == null ? null : configuration.getPublicUrl());
        String publicAuthority = publicUrl == null ? null : publicUrl.getRawAuthority();
        String called = StringUtils.trimToNull(host);
        if (called != null && !isLocalName(hostOf(called))
                && (publicUrl == null || !hostOf(called).equalsIgnoreCase(hostOf(StringUtils.defaultString(publicAuthority))))) {
            return false;
        }
        if (origin != null) {
            URI from = uri(origin.strip());
            if (from == null || from.getScheme() == null || from.getRawAuthority() == null) {
                return false;
            }
            boolean sameAsHost = called != null && from.getRawAuthority().equalsIgnoreCase(called);
            boolean sameAsPublic = publicUrl != null && publicAuthority != null
                    && from.getScheme().equalsIgnoreCase(publicUrl.getScheme()) && from.getRawAuthority().equalsIgnoreCase(publicAuthority);
            if (!sameAsHost && !sameAsPublic) {
                return false;
            }
        }
        if (fetchSite != null) {
            String site = fetchSite.strip().toLowerCase(Locale.ROOT);
            return site.equals("same-origin") || site.equals("none");
        }
        return true;
    }

    private static URI uri(String text) {
        if (StringUtils.isBlank(text)) {
            return null;
        }
        try {
            return new URI(text);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /** The host of {@code host[:port]}, an IPv6 address with its brackets. */
    static String hostOf(String authority) {
        String text = authority.strip();
        int at = text.lastIndexOf('@');
        if (at >= 0) {
            text = text.substring(at + 1);
        }
        if (text.startsWith("[")) {
            int end = text.indexOf(']');
            return end < 0 ? text : text.substring(0, end + 1);
        }
        int colon = text.indexOf(':');
        return colon < 0 ? text : text.substring(0, colon);
    }

    /** A loopback name or an IP address written as one (IPv4 in four decimal parts, IPv6 in brackets). */
    static boolean isLocalName(String host) {
        String name = StringUtils.removeEnd(host.toLowerCase(Locale.ROOT), ".");
        if (name.equals("localhost") || name.endsWith(".localhost")) {
            return true;
        }
        if (name.startsWith("[") && name.endsWith("]")) {
            return name.length() > 2 && name.substring(1, name.length() - 1).chars()
                    .allMatch(c -> c == ':' || c == '.' || Character.digit(c, 16) >= 0);
        }
        String[] parts = name.split("\\.", -1);
        if (parts.length != 4) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty() || part.length() > 3 || !part.chars().allMatch(c -> c >= '0' && c <= '9') || Integer.parseInt(part) > 255) {
                return false;
            }
        }
        return true;
    }
}
