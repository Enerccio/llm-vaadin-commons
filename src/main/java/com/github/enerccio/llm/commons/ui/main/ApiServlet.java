package com.github.enerccio.llm.commons.ui.main;

import com.github.enerccio.llm.commons.api.ApiCallOrigin;
import com.github.enerccio.llm.commons.api.ApiDispatcher;
import com.github.enerccio.llm.commons.api.ApiRequest;
import com.github.enerccio.llm.commons.api.ApiResponse;
import com.github.enerccio.llm.commons.api.OAuthEndpoint;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * The HTTP API under {@value #PATH}: reads the request (the body up to a limit) and hands it to {@link ApiDispatcher}, which does
 * everything else. It never creates a session of the container. Registered by the application's web initializer; the prefix
 * mapping goes before the {@code /*} of the Vaadin servlet.
 */
public class ApiServlet extends HttpServlet {

    public static final String PATH = "/api/*";

    /** A JAR of an extension. */
    static final int MAX_UPLOAD_BYTES = 256 * 1024 * 1024;
    /** Anything else (the arguments of a command, long texts in them). */
    static final int MAX_BODY_BYTES = 16 * 1024 * 1024;

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader("Cache-Control", "no-store");
        WebApplicationContext context = WebApplicationContextUtils.getWebApplicationContext(getServletContext());
        if (context == null) {
            write(response, ApiResponse.error(503, "The application is starting"));
            return;
        }

        String path = request.getRequestURI().substring(request.getContextPath().length());
        ApiDispatcher dispatcher = context.getBean(ApiDispatcher.class);
        String authorization = request.getHeader("Authorization");
        // the key first: the body of a caller without one is never read into memory
        ApiKeyService.Principal principal;
        try {
            principal = dispatcher.authenticate(authorization, origin(context, request));
        } catch (Exception e) {
            log("API: the key could not be checked", e);
            write(response, ApiResponse.error(500, "Internal error"));
            return;
        }
        byte[] body = new byte[0];
        if (principal != null) {
            int limit = bodyLimit(request.getMethod(), path, principal);
            if (request.getContentLengthLong() > limit) {
                write(response, ApiResponse.error(413, "The body is larger than " + limit + " bytes"));
                return;
            }
            body = read(request.getInputStream(), limit);
            if (body == null) {
                write(response, ApiResponse.error(413, "The body is larger than " + limit + " bytes"));
                return;
            }
        }

        Map<String, String> query;
        try {
            query = query(request.getQueryString());
        } catch (IllegalArgumentException e) {
            write(response, ApiResponse.error(400, "The query string is not valid: a % is followed by two hexadecimal digits"));
            return;
        }
        ApiRequest apiRequest = new ApiRequest(request.getMethod(), path, query, authorization, body);
        ApiResponse answer = dispatcher.handle(apiRequest, principal);
        if (answer.status() == 401) {
            answer = answer.withHeader("WWW-Authenticate", challenge(context, request));
        }
        write(response, answer);
    }

    /**
     * Where the call came from: its {@code Origin}, {@code Host} and {@code Sec-Fetch-Site} headers, and whether it arrived on the
     * local socket. Without credentials only a call of the server's own is let in by no auth.
     */
    static ApiCallOrigin origin(WebApplicationContext context, HttpServletRequest request) {
        boolean local = context.getBean(ApiAccessService.class).configuration()
                .isLocalSocket(request.getLocalAddr(), request.getLocalPort());
        return new ApiCallOrigin(request.getHeader("Origin"), request.getHeader("Host"), request.getHeader("Sec-Fetch-Site"), local);
    }

    /**
     * The challenge of a call without a valid token: with the URL of the API's metadata (RFC 9728) while the login of clients is
     * offered, so an MCP client finds where to log in.
     */
    private String challenge(WebApplicationContext context, HttpServletRequest request) {
        try {
            return new OAuthEndpoint(context.getBean(ApiKeyService.class), context.getBean(ApiAccessService.class), null)
                    .challenge(OAuthServlet.baseUrl(request));
        } catch (Exception e) {
            log("API: the challenge could not be made", e);
            return "Bearer";
        }
    }

    /**
     * The most bytes of a body that are read: {@link #MAX_UPLOAD_BYTES} for the upload of an extension by a key with the scope for
     * it, {@link #MAX_BODY_BYTES} for every other call.
     */
    static int bodyLimit(String method, String path, ApiKeyService.Principal principal) {
        return ApiDispatcher.isExtensionUpload(method, path, principal) ? MAX_UPLOAD_BYTES : MAX_BODY_BYTES;
    }

    /**
     * The parameters of the query string, the first value of each. Not {@code getParameterMap()}: for a body sent as a form (what
     * {@code curl -d} does by default) it would read the body.
     *
     * @throws IllegalArgumentException when a {@code %} is not followed by two hexadecimal digits
     */
    static Map<String, String> query(String queryString) {
        Map<String, String> query = new HashMap<>();
        if (queryString == null || queryString.isEmpty()) {
            return query;
        }
        for (String pair : queryString.split("&")) {
            int eq = pair.indexOf('=');
            String name = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8);
            String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            if (!name.isEmpty()) {
                query.putIfAbsent(name, value);
            }
        }
        return query;
    }

    /**
     * The body, null when it is over the limit.
     */
    private static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[64 * 1024];
        int total = 0;
        int n;
        while ((n = in.read(buffer)) > 0) {
            total += n;
            if (total > limit) {
                return null;
            }
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static void write(HttpServletResponse response, ApiResponse answer) throws IOException {
        response.setStatus(answer.status());
        response.setContentType(answer.contentType());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        answer.headers().forEach(response::setHeader);
        response.setContentLength(answer.body().length);
        response.getOutputStream().write(answer.body());
    }
}
