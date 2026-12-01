package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.bound.ApiRequestAttributes;
import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.DeviceAuthorizationService;
import com.github.enerccio.llm.commons.protocol.auth.AuthProtocol;
import com.github.enerccio.llm.commons.protocol.auth.DeviceAuthorization;
import com.github.enerccio.llm.commons.protocol.auth.LocalToken;
import com.github.enerccio.llm.commons.protocol.auth.OAuthEndpoints;
import com.github.enerccio.llm.commons.protocol.auth.OAuthError;
import com.github.enerccio.llm.commons.protocol.auth.OAuthMetadata;
import com.github.enerccio.llm.commons.protocol.auth.TokenResponse;
import com.github.enerccio.llm.commons.protocol.auth.AuthInfo;
import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The OAuth side of the HTTP API ({@link AuthProtocol}): the server's metadata, the device authorization grant with refresh tokens,
 * and the token of a client on the server's own machine. Everything but the HTTP of {@code OAuthServlet}, so it is tested without a
 * container. The application maps the servlet to {@value AuthProtocol#OAUTH}{@code /*} and {@value AuthProtocol#OAUTH_METADATA}.
 */
public class OAuthEndpoint {

    private static final Logger log = LoggerFactory.getLogger(OAuthEndpoint.class);
    private static final String JSON = "application/json; charset=utf-8";
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private final ApiKeyService apiKeyService;
    private final ApiAccessService apiAccessService;
    private final DeviceAuthorizationService deviceAuthorizationService;

    /** The endpoint on the services of the application. */
    public OAuthEndpoint(ApiKeyService apiKeyService, ApiAccessService apiAccessService,
                         DeviceAuthorizationService deviceAuthorizationService) {
        this.apiKeyService = apiKeyService;
        this.apiAccessService = apiAccessService;
        this.deviceAuthorizationService = deviceAuthorizationService;
    }

    /**
     * Answers a call.
     *
     * @param method  the HTTP method
     * @param path    the path without the context path
     * @param body    the body (a form, {@code application/x-www-form-urlencoded}), may be empty
     * @param baseUrl the URL of the server as the client reached it, without a slash at the end
     * @param local   whether the call arrived on the local socket ({@link ApiConfiguration#isLocalSocket})
     */
    public ApiResponse handle(String method, String path, byte[] body, String baseUrl, boolean local) {
        // nobody yet: what a service asks for the user of meanwhile must not open a session of the container
        try (ApiRequestAttributes anonymous = new ApiRequestAttributes(new User(), new SessionPoint());
             InRequestScope _ = new InRequestScope(anonymous)) {
            String clean = StringUtils.removeEnd(path, "/");
            String base = apiAccessService.configuration().baseUrl(baseUrl);
            if (clean.equals(AuthProtocol.OAUTH_METADATA)) {
                return metadata(base);
            }
            if (clean.equals(AuthProtocol.LOCAL)) {
                return local(method, form(body), local);
            }
            if (!"POST".equalsIgnoreCase(method)) {
                return oauthError(405, "invalid_request", "Use POST");
            }
            if (!apiAccessService.get().oauth()) {
                return oauthError(503, "unavailable", "The device login is turned off on this server");
            }
            Map<String, String> form = form(body);
            if (clean.equals(AuthProtocol.DEVICE_AUTHORIZATION)) {
                return deviceAuthorization(form, base);
            }
            if (clean.equals(AuthProtocol.TOKEN)) {
                return token(form);
            }
            return oauthError(404, "invalid_request", "Not found: " + path);
        } catch (Exception e) {
            log.error("OAuth: {} {} failed", method, path, e);
            return oauthError(500, "server_error", "Internal error");
        }
    }

    /**
     * How the server takes calls now, for an application's description of its API (what its {@code GET} of the API answers): the
     * methods offered and, while the device login is, its endpoints.
     *
     * @param baseUrl the URL of the server as the client reached it
     */
    public AuthInfo authInfo(String baseUrl) throws Exception {
        List<AuthMethod> methods = apiAccessService.methods();
        String base = apiAccessService.configuration().baseUrl(baseUrl);
        OAuthEndpoints endpoints = methods.contains(AuthMethod.OAUTH)
                ? new OAuthEndpoints(base + AuthProtocol.DEVICE_AUTHORIZATION, base + AuthProtocol.TOKEN, AuthProtocol.verificationUri(base))
                : null;
        return new AuthInfo(methods, endpoints);
    }

    private ApiResponse metadata(String base) throws Exception {
        if (!apiAccessService.get().oauth()) {
            return ApiResponse.error(404, "The device login is not offered");
        }
        return json(200, new OAuthMetadata(base, base + AuthProtocol.DEVICE_AUTHORIZATION, base + AuthProtocol.TOKEN,
                List.of(AuthProtocol.DEVICE_CODE_GRANT, AuthProtocol.REFRESH_TOKEN_GRANT), List.of("none")));
    }

    /** The token of a client on the server's own machine; for a call that did not come over the local socket an unknown path. */
    private ApiResponse local(String method, Map<String, String> form, boolean local) throws Exception {
        if (!local) {
            return oauthError(404, "invalid_request", "Not found: " + AuthProtocol.LOCAL);
        }
        if (!"POST".equalsIgnoreCase(method)) {
            return oauthError(405, "invalid_request", "Use POST");
        }
        User user = apiAccessService.localUser();
        if (user == null) {
            return oauthError(409, "no_user", "Nobody has an account yet: open " + BuildInfo.current().getName()
                    + " in the browser and make the first one");
        }
        String clientId = StringUtils.defaultIfBlank(form.get("client_id"), BuildInfo.current().getId());
        try (ApiRequestAttributes attributes = new ApiRequestAttributes(user, new SessionPoint());
             InRequestScope _ = new InRequestScope(attributes)) {
            ApiKeyService.Issued issued = apiKeyService.issueLocal(StringUtils.defaultIfBlank(form.get("client_name"), clientId), clientId);
            return json(200, new LocalToken(issued.accessToken(), "Bearer", issued.expiresInSeconds()));
        } catch (IllegalArgumentException e) {
            return oauthError(400, "invalid_request", e.getMessage());
        }
    }

    private ApiResponse deviceAuthorization(Map<String, String> form, String base) throws Exception {
        if (StringUtils.isBlank(form.get("client_id"))) {
            return oauthError(400, "invalid_request", "client_id is missing");
        }
        try {
            DeviceAuthorization codes = deviceAuthorizationService.start(form.get("client_id"), form.get("client_name"), base,
                    form.get(AuthProtocol.PAIRING_OFFER));
            return json(200, codes);
        } catch (IllegalArgumentException e) {
            return oauthError(400, "invalid_request", e.getMessage());
        } catch (IllegalStateException e) {
            return oauthError(503, "unavailable", e.getMessage());
        }
    }

    private ApiResponse token(Map<String, String> form) throws Exception {
        String grant = StringUtils.defaultString(form.get("grant_type"));
        if (grant.equals(AuthProtocol.DEVICE_CODE_GRANT)) {
            DeviceAuthorizationService.Poll poll = deviceAuthorizationService.poll(form.get("device_code"));
            if (poll.issued() == null) {
                return oauthError(400, poll.error(), null);
            }
            return json(200, tokens(poll.issued()));
        }
        if (grant.equals(AuthProtocol.REFRESH_TOKEN_GRANT)) {
            ApiKeyService.Issued issued = apiKeyService.refresh(form.get("refresh_token"));
            if (issued == null) {
                return oauthError(400, "invalid_grant", "The refresh token is not valid: approve the device again");
            }
            return json(200, tokens(issued));
        }
        return oauthError(400, "unsupported_grant_type", "Supported: " + AuthProtocol.DEVICE_CODE_GRANT + ", "
                + AuthProtocol.REFRESH_TOKEN_GRANT);
    }

    private static TokenResponse tokens(ApiKeyService.Issued issued) {
        return new TokenResponse(issued.accessToken(), "Bearer", issued.expiresInSeconds(), issued.refreshToken());
    }

    private static ApiResponse oauthError(int status, String error, String description) {
        return json(status, new OAuthError(error, description));
    }

    private static ApiResponse json(int status, Object value) {
        return new ApiResponse(status, JSON, GSON.toJson(value).getBytes(StandardCharsets.UTF_8), null);
    }

    /** The fields of a form body ({@code a=1&b=2}), the first value of each. */
    static Map<String, String> form(byte[] body) {
        Map<String, String> form = new HashMap<>();
        if (body == null || body.length == 0) {
            return form;
        }
        for (String pair : new String(body, StandardCharsets.UTF_8).split("&")) {
            int eq = pair.indexOf('=');
            String name = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8).strip();
            String value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            if (!name.isEmpty()) {
                form.putIfAbsent(name, value);
            }
        }
        return form;
    }
}
