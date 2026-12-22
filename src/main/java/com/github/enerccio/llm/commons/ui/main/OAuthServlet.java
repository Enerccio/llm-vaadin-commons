package com.github.enerccio.llm.commons.ui.main;

import com.github.enerccio.llm.commons.api.ApiResponse;
import com.github.enerccio.llm.commons.api.OAuthEndpoint;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.AuthorizationCodeService;
import com.github.enerccio.llm.commons.domain.security.service.DeviceAuthorizationService;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.protocol.auth.AuthProtocol;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.context.support.WebApplicationContextUtils;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * The OAuth endpoints of the login of clients ({@link AuthProtocol}): reads the call (a small form) and hands it to
 * {@link OAuthEndpoint}. It never creates a session of the container. Registered by the application's web initializer with
 * {@link #PATHS} (before the {@code /*} of the Vaadin servlet); needs the beans of {@link ApiKeyService}, {@link ApiAccessService}
 * and {@link DeviceAuthorizationService}, and offers the authorization code grant when the application has a bean of
 * {@link AuthorizationCodeService}.
 */
public class OAuthServlet extends HttpServlet {

    /** The mappings of the servlet. */
    public static final String[] PATHS = {AuthProtocol.OAUTH + "/*", AuthProtocol.OAUTH_METADATA,
            AuthProtocol.PROTECTED_RESOURCE_METADATA, AuthProtocol.PROTECTED_RESOURCE_METADATA + "/*"};

    /** The most bytes of a form. */
    static final int MAX_BODY_BYTES = 64 * 1024;

    private transient volatile OAuthEndpoint endpoint;

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader("Cache-Control", "no-store");
        WebApplicationContext context = WebApplicationContextUtils.getWebApplicationContext(getServletContext());
        if (context == null) {
            write(response, ApiResponse.error(503, "The application is starting"));
            return;
        }
        if (request.getContentLengthLong() > MAX_BODY_BYTES) {
            write(response, ApiResponse.error(413, "The body is larger than " + MAX_BODY_BYTES + " bytes"));
            return;
        }
        byte[] body = read(request.getInputStream());
        if (body == null) {
            write(response, ApiResponse.error(413, "The body is larger than " + MAX_BODY_BYTES + " bytes"));
            return;
        }
        ApiAccessService access = context.getBean(ApiAccessService.class);
        boolean local = access.configuration().isLocalSocket(request.getLocalAddr(), request.getLocalPort());
        String path = request.getRequestURI().substring(request.getContextPath().length());
        Map<String, String> query;
        try {
            query = OAuthEndpoint.form(query(request.getQueryString()));
        } catch (OAuthEndpoint.MalformedFormException e) {
            write(response, ApiResponse.error(400, e.getMessage()));
            return;
        }
        write(response, endpoint(context).handle(request.getMethod(), path, query, body, baseUrl(request), local,
                request.getRemoteAddr()));
    }

    private OAuthEndpoint endpoint(WebApplicationContext context) {
        if (endpoint == null) {
            endpoint = new OAuthEndpoint(context.getBean(ApiKeyService.class), context.getBean(ApiAccessService.class),
                    context.getBean(DeviceAuthorizationService.class), context.getBean(UserService.class))
                    .withAuthorizationCodes(context.getBeanProvider(AuthorizationCodeService.class).getIfAvailable());
        }
        return endpoint;
    }

    /**
     * The URL of the server as the client reached it (the Host it sent), without a slash at the end. Behind a reverse proxy that
     * ends TLS the call comes as {@code http}: its {@code X-Forwarded-Proto} names the scheme the client used.
     */
    public static String baseUrl(HttpServletRequest request) {
        String host = request.getHeader("Host");
        if (host == null || host.isBlank()) {
            int port = request.getServerPort();
            boolean standard = ("http".equals(request.getScheme()) && port == 80) || ("https".equals(request.getScheme()) && port == 443);
            host = request.getServerName() + (standard ? "" : ":" + port);
        }
        return scheme(request.getScheme(), request.getHeader("X-Forwarded-Proto")) + "://" + host + request.getContextPath();
    }

    /**
     * The scheme the client used: the first of {@code X-Forwarded-Proto} when it is {@code http} or {@code https}, else the one of
     * the call. The header only changes the links in the answer to the client that sent it, so it is believed from anyone.
     */
    public static String scheme(String scheme, String forwardedProto) {
        if (forwardedProto != null) {
            String first = forwardedProto.split(",", 2)[0].trim().toLowerCase(java.util.Locale.ROOT);
            if (first.equals("http") || first.equals("https")) {
                return first;
            }
        }
        return scheme;
    }

    private static byte[] query(String queryString) {
        return queryString == null ? new byte[0] : queryString.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int total = 0;
        int n;
        while ((n = in.read(buffer)) > 0) {
            total += n;
            if (total > MAX_BODY_BYTES) {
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
