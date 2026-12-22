package com.github.enerccio.llm.commons.api;

import com.github.enerccio.llm.commons.bound.ApiRequestAttributes;
import com.github.enerccio.llm.commons.bound.SessionPoint;
import com.github.enerccio.llm.commons.bound.ThreadCopyRequestAttributes.InRequestScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.ApiScopes;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.domain.security.service.AuthorizationCodeService;
import com.github.enerccio.llm.commons.domain.security.service.DeviceAuthorizationService;
import com.github.enerccio.llm.commons.domain.security.service.UserService;
import com.github.enerccio.llm.commons.protocol.auth.AuthProtocol;
import com.github.enerccio.llm.commons.protocol.auth.ClientRegistration;
import com.github.enerccio.llm.commons.protocol.auth.ProtectedResourceMetadata;
import com.github.enerccio.llm.commons.protocol.auth.DeviceAuthorization;
import com.github.enerccio.llm.commons.protocol.auth.LocalToken;
import com.github.enerccio.llm.commons.protocol.auth.OAuthEndpoints;
import com.github.enerccio.llm.commons.protocol.auth.OAuthError;
import com.github.enerccio.llm.commons.protocol.auth.OAuthMetadata;
import com.github.enerccio.llm.commons.protocol.auth.TokenResponse;
import com.github.enerccio.llm.commons.protocol.auth.AuthInfo;
import com.github.enerccio.llm.commons.protocol.auth.AuthMethod;
import com.github.enerccio.llm.commons.utils.AppClock;
import com.github.enerccio.llm.commons.utils.BuildInfo;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The OAuth side of the HTTP API ({@link AuthProtocol}): the server's metadata and the API's as a protected resource, the device
 * authorization grant with refresh tokens, the password grant of the application's own apps, the authorization code grant with PKCE
 * and the registration of its clients (with an {@link AuthorizationCodeService}: MCP clients), and the token of a client on the
 * server's own machine. Everything but the HTTP of {@code OAuthServlet}, so it is tested without a container. The application maps the
 * servlet to {@code OAuthServlet.PATHS}.
 */
public class OAuthEndpoint {

    private static final Logger log = LoggerFactory.getLogger(OAuthEndpoint.class);
    private static final String JSON = "application/json; charset=utf-8";
    private static final Gson GSON = new GsonBuilder().serializeNulls().create();

    private final ApiKeyService apiKeyService;
    private final ApiAccessService apiAccessService;
    private final DeviceAuthorizationService deviceAuthorizationService;
    private final UserService userService;
    private AuthorizationCodeService authorizationCodeService;

    /** The endpoint on the services of the application, without the password grant. */
    public OAuthEndpoint(ApiKeyService apiKeyService, ApiAccessService apiAccessService,
                         DeviceAuthorizationService deviceAuthorizationService) {
        this(apiKeyService, apiAccessService, deviceAuthorizationService, null);
    }

    /**
     * The endpoint on the services of the application.
     *
     * @param userService checks the login and password of the {@link AuthProtocol#PASSWORD_GRANT}; null for no password grant
     */
    public OAuthEndpoint(ApiKeyService apiKeyService, ApiAccessService apiAccessService,
                         DeviceAuthorizationService deviceAuthorizationService, UserService userService) {
        this.apiKeyService = apiKeyService;
        this.apiAccessService = apiAccessService;
        this.deviceAuthorizationService = deviceAuthorizationService;
        this.userService = userService;
    }

    /**
     * Offers the authorization code grant and the registration of its clients; null (the default) for none.
     *
     * @return this
     */
    public OAuthEndpoint withAuthorizationCodes(AuthorizationCodeService authorizationCodeService) {
        this.authorizationCodeService = authorizationCodeService;
        return this;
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
        return handle(method, path, body, baseUrl, local, null);
    }

    /**
     * Answers a call.
     *
     * @param clientAddress the address the call came from, which throttles the attempts of the password grant per address; null to
     *                      throttle per login only
     * @see #handle(String, String, byte[], String, boolean)
     */
    public ApiResponse handle(String method, String path, byte[] body, String baseUrl, boolean local, String clientAddress) {
        return handle(method, path, Map.of(), body, baseUrl, local, clientAddress);
    }

    /**
     * Answers a call.
     *
     * @param query the parameters of the query string (the first value of each), for {@value AuthProtocol#AUTHORIZE}
     * @see #handle(String, String, byte[], String, boolean, String)
     */
    public ApiResponse handle(String method, String path, Map<String, String> query, byte[] body, String baseUrl, boolean local,
                              String clientAddress) {
        // nobody yet: what a service asks for the user of meanwhile must not open a session of the container
        try (ApiRequestAttributes anonymous = new ApiRequestAttributes(new User(), new SessionPoint());
             InRequestScope _ = new InRequestScope(anonymous)) {
            String clean = StringUtils.removeEnd(path, "/");
            String base = apiAccessService.configuration().baseUrl(baseUrl);
            if (clean.equals(AuthProtocol.OAUTH_METADATA)) {
                return metadata(base);
            }
            if (clean.equals(AuthProtocol.PROTECTED_RESOURCE_METADATA) || clean.startsWith(AuthProtocol.PROTECTED_RESOURCE_METADATA + "/")) {
                return protectedResource(base);
            }
            if (clean.equals(AuthProtocol.LOCAL)) {
                return local(method, form(body), local);
            }
            if (clean.equals(AuthProtocol.AUTHORIZE) && authorizationCodeService != null) {
                if (!"GET".equalsIgnoreCase(method) && !"POST".equalsIgnoreCase(method)) {
                    return oauthError(405, "invalid_request", "Use GET");
                }
                return authorize(query == null || query.isEmpty() ? form(body) : query, base);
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
                return token(form, clientAddress);
            }
            if (clean.equals(AuthProtocol.REGISTER) && authorizationCodeService != null) {
                return register(body);
            }
            return oauthError(404, "invalid_request", "Not found: " + path);
        } catch (MalformedFormException e) {
            return oauthError(400, "invalid_request", e.getMessage());
        } catch (Exception e) {
            log.error("OAuth: {} {} failed", method, path, e);
            return oauthError(500, "server_error", "Internal error");
        }
    }

    /** A form or a query string that can't be read: a {@code %} that is not followed by two hexadecimal digits. */
    public static final class MalformedFormException extends IllegalArgumentException {
        MalformedFormException() {
            super("The form or the query string is not valid: a % is followed by two hexadecimal digits");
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
        List<String> grants = new ArrayList<>(List.of(AuthProtocol.DEVICE_CODE_GRANT, AuthProtocol.REFRESH_TOKEN_GRANT));
        if (userService != null) {
            grants.add(AuthProtocol.PASSWORD_GRANT);
        }
        if (authorizationCodeService == null) {
            return json(200, new OAuthMetadata(base, base + AuthProtocol.DEVICE_AUTHORIZATION, base + AuthProtocol.TOKEN, grants,
                    List.of("none")));
        }
        grants.add(1, AuthProtocol.AUTHORIZATION_CODE_GRANT);
        return json(200, new OAuthMetadata(base, base + AuthProtocol.DEVICE_AUTHORIZATION, base + AuthProtocol.TOKEN, grants,
                List.of("none"), base + AuthProtocol.AUTHORIZE, base + AuthProtocol.REGISTER, List.of("code"), List.of("S256"),
                scopeNames()));
    }

    /** The API as a protected resource (RFC 9728): its tokens come from this server. */
    private ApiResponse protectedResource(String base) throws Exception {
        if (!apiAccessService.get().oauth()) {
            return ApiResponse.error(404, "The login of clients is not offered");
        }
        return json(200, new ProtectedResourceMetadata(base + ApiDispatcher.PREFIX, List.of(base), scopeNames(), List.of("header"),
                BuildInfo.current().getName()));
    }

    /**
     * The {@code WWW-Authenticate} header of a call of the API without a valid token: where its metadata is, while OAuth is offered.
     *
     * @param baseUrl the URL of the server as the client reached it
     */
    public String challenge(String baseUrl) throws Exception {
        String realm = "Bearer realm=\"" + BuildInfo.current().getId() + "\"";
        try (ApiRequestAttributes anonymous = new ApiRequestAttributes(new User(), new SessionPoint());
             InRequestScope _ = new InRequestScope(anonymous)) {
            if (!apiAccessService.get().oauth()) {
                return realm;
            }
            return realm + ", resource_metadata=\"" + apiAccessService.configuration().baseUrl(baseUrl)
                    + AuthProtocol.PROTECTED_RESOURCE_METADATA + "\"";
        }
    }

    private static List<String> scopeNames() {
        return ApiScopes.sorted(ApiScopes.deviceScopes()).stream().map(ApiScope::name).toList();
    }

    /** The authorization request of a browser: the page where the user allows the client, or back to the client with an error. */
    private ApiResponse authorize(Map<String, String> query, String base) throws Exception {
        if (!apiAccessService.get().oauth()) {
            return page(503, "The login of clients is turned off on this server.");
        }
        AuthorizationCodeService.Started started;
        try {
            started = authorizationCodeService.start(base, query.get("client_id"), query.get("redirect_uri"), query.get("response_type"),
                    query.get("state"), query.get("code_challenge"), query.get("code_challenge_method"));
        } catch (IllegalArgumentException e) {
            return page(400, e.getMessage());
        } catch (IllegalStateException e) {
            return page(503, e.getMessage());
        }
        String location = started.requestId() == null ? started.errorRedirect() : AuthProtocol.authorizationUri(base, started.requestId());
        return new ApiResponse(302, "text/plain; charset=utf-8", new byte[0], Map.of("Location", location));
    }

    /** The registration of a client (RFC 7591): a public one, whatever authentication it asked for. */
    private ApiResponse register(byte[] body) {
        JsonObject request;
        try {
            JsonElement parsed = JsonParser.parseString(new String(body == null ? new byte[0] : body, StandardCharsets.UTF_8));
            request = parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (RuntimeException e) {
            request = null;
        }
        if (request == null) {
            return oauthError(400, "invalid_client_metadata", "The body is a JSON object");
        }
        List<String> uris = new ArrayList<>();
        try {
            if (request.has("redirect_uris") && request.get("redirect_uris").isJsonArray()) {
                request.getAsJsonArray("redirect_uris").forEach(uri -> uris.add(uri.getAsString()));
            }
            String name = request.has("client_name") && request.get("client_name").isJsonPrimitive()
                    ? request.get("client_name").getAsString() : null;
            AuthorizationCodeService.Client client = authorizationCodeService.register(name, uris);
            return json(201, new ClientRegistration(client.clientId(), AppClock.now().getTime() / 1000, client.name(), client.redirectUris(),
                    List.of(AuthProtocol.AUTHORIZATION_CODE_GRANT, AuthProtocol.REFRESH_TOKEN_GRANT), List.of("code"), "none"));
        } catch (IllegalArgumentException | UnsupportedOperationException | IllegalStateException e) {
            return oauthError(400, "invalid_redirect_uri", e.getMessage());
        }
    }

    /** A page for the browser of an authorization request that can't go back to its client. */
    private static ApiResponse page(int status, String message) {
        String text = "<!doctype html><meta charset=\"utf-8\"><title>" + escape(BuildInfo.current().getName()) + "</title>"
                + "<body style=\"font-family:sans-serif;max-width:40em;margin:4em auto;padding:0 1em\"><h1>"
                + escape(BuildInfo.current().getName()) + "</h1><p>" + escape(message) + "</p></body>";
        return new ApiResponse(status, "text/html; charset=utf-8", text.getBytes(StandardCharsets.UTF_8), null);
    }

    private static String escape(String text) {
        return StringUtils.defaultString(text).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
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

    private ApiResponse token(Map<String, String> form, String clientAddress) throws Exception {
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
        if (grant.equals(AuthProtocol.PASSWORD_GRANT) && userService != null) {
            return password(form, clientAddress);
        }
        if (grant.equals(AuthProtocol.AUTHORIZATION_CODE_GRANT) && authorizationCodeService != null) {
            try {
                ApiKeyService.Issued issued = authorizationCodeService.exchange(form.get("code"), form.get("client_id"),
                        form.get("redirect_uri"), form.get("code_verifier"));
                if (issued == null) {
                    return oauthError(400, "invalid_grant", "The code is not valid (expired, used, or for another client or verifier)");
                }
                return json(200, tokens(issued));
            } catch (SecurityException e) {
                return oauthError(403, "access_denied", "This user may not use the API: an administrator allows it");
            } catch (IllegalArgumentException e) {
                return oauthError(400, "invalid_request", e.getMessage());
            } catch (IllegalStateException e) {
                return oauthError(503, "unavailable", e.getMessage());
            }
        }
        return oauthError(400, "unsupported_grant_type", "Supported: " + AuthProtocol.DEVICE_CODE_GRANT + ", "
                + AuthProtocol.REFRESH_TOKEN_GRANT + (userService == null ? "" : ", " + AuthProtocol.PASSWORD_GRANT)
                + (authorizationCodeService == null ? "" : ", " + AuthProtocol.AUTHORIZATION_CODE_GRANT));
    }

    /** The tokens of a client that logs in with the user's login and password, as a device the user approved gets them. */
    private ApiResponse password(Map<String, String> form, String clientAddress) throws Exception {
        String username = StringUtils.strip(form.get("username"));
        String clientId = form.get("client_id");
        if (StringUtils.isBlank(username) || StringUtils.isBlank(clientId)) {
            return oauthError(400, "invalid_request", "username and client_id are needed");
        }
        // throttled and locked out as the login page is; the answer does not tell a wrong login from a wrong password
        if (!userService.authenticate(username, StringUtils.defaultString(form.get("password")), clientAddress)) {
            return oauthError(400, "invalid_grant", "Wrong login or password, or too many attempts: wait a while");
        }
        User user = userService.findByName(username);
        if (user == null) {
            return oauthError(400, "invalid_grant", "Wrong login or password, or too many attempts: wait a while");
        }
        try (ApiRequestAttributes attributes = new ApiRequestAttributes(user, new SessionPoint());
             InRequestScope _ = new InRequestScope(attributes)) {
            return json(200, tokens(apiKeyService.issueDevice(StringUtils.defaultIfBlank(form.get("client_name"), clientId),
                    clientId)));
        } catch (SecurityException e) {
            return oauthError(403, "access_denied", "This user may not use the API: an administrator allows it");
        } catch (IllegalArgumentException e) {
            return oauthError(400, "invalid_request", e.getMessage());
        } catch (IllegalStateException e) {
            return oauthError(503, "unavailable", e.getMessage());
        }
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

    /**
     * The fields of a form body or a query string ({@code a=1&b=2}), the first value of each.
     *
     * @throws MalformedFormException when a {@code %} is not followed by two hexadecimal digits; {@link #handle} answers {@code 400}
     */
    public static Map<String, String> form(byte[] body) {
        Map<String, String> form = new HashMap<>();
        if (body == null || body.length == 0) {
            return form;
        }
        for (String pair : new String(body, StandardCharsets.UTF_8).split("&")) {
            int eq = pair.indexOf('=');
            String name;
            String value;
            try {
                name = URLDecoder.decode(eq < 0 ? pair : pair.substring(0, eq), StandardCharsets.UTF_8).strip();
                value = eq < 0 ? "" : URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                throw new MalformedFormException();
            }
            if (!name.isEmpty()) {
                form.putIfAbsent(name, value);
            }
        }
        return form;
    }
}
