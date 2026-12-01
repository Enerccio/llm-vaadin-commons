package com.github.enerccio.llm.commons.domain.service.gpu;

import java.net.URI;
import java.util.Locale;

/**
 * The card arbiter of a GPU: gpu-control's {@code /gpu/lease}, a WebSocket that gives the card to one program at a time and switches it
 * itself (see {@code tools/gpu-control/README.md} of the application). A GPU with one takes and gives back its lease instead of trusting
 * what the card holds.
 *
 * @param url   as the administrator wrote it: {@code wss://host/gpu/lease}, or the root of gpu-control ({@code http://gpu-control:8000})
 * @param token the {@code GPU_CONTROL_TOKEN}, sent as {@code X-Control-Token} (null: none)
 * @param owner the name the other programs see as the holder (the id of the application)
 */
public record CardArbiterEndpoint(String url, String token, String owner) {

    /** The path of the lease on gpu-control. */
    public static final String LEASE_PATH = "/gpu/lease";

    /**
     * The address of the WebSocket: {@code http(s)} becomes {@code ws(s)}, an address without a path gets {@link #LEASE_PATH}.
     *
     * @throws IllegalArgumentException an address that is not ws, wss, http or https
     */
    public URI leaseUri() {
        URI uri = URI.create(url.strip());
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        scheme = switch (scheme) {
            case "ws", "http" -> "ws";
            case "wss", "https" -> "wss";
            default -> throw new IllegalArgumentException("The address of a card arbiter starts with ws://, wss://, http:// or https://");
        };
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() || uri.getRawPath().equals("/") ? LEASE_PATH : uri.getRawPath();
        return URI.create(scheme + "://" + uri.getRawAuthority() + path + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()));
    }

    @Override
    public String toString() {
        // never the token
        return "CardArbiterEndpoint[" + url + ", " + owner + "]";
    }
}
