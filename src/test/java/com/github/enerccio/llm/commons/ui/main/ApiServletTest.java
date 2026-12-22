package com.github.enerccio.llm.commons.ui.main;

import com.github.enerccio.llm.commons.api.ApiConfiguration;
import com.github.enerccio.llm.commons.api.ApiDispatcher;
import com.github.enerccio.llm.commons.domain.security.model.ApiScope;
import com.github.enerccio.llm.commons.domain.security.model.User;
import com.github.enerccio.llm.commons.domain.security.permissions.PermissionType;
import com.github.enerccio.llm.commons.domain.security.service.ApiKeyService;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import jakarta.servlet.ServletInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The servlet of the API checks the key before it reads the body: a caller without a key can't make the server hold
 * a body in memory, and the large limit is only for the upload of an extension by a key that may do it.
 */
class ApiServletTest extends PlatformTestBase {

    @Autowired
    private WebApplicationContext applicationContext;

    @Autowired
    private ApiKeyService apiKeyService;

    @Autowired
    private ApiConfiguration configuration;

    /** A request that tells whether its body was asked for. */
    private static final class Request extends MockHttpServletRequest {
        final AtomicBoolean bodyRead = new AtomicBoolean();

        Request(String method, String path, String token, String body) {
            super(method, path);
            if (token != null) {
                addHeader("Authorization", "Bearer " + token);
            }
            setContent(body.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        public ServletInputStream getInputStream() {
            bodyRead.set(true);
            return super.getInputStream();
        }
    }

    private MockHttpServletResponse call(Request request) throws Exception {
        ApiServlet servlet = new ApiServlet();
        servlet.init(new MockServletConfig(applicationContext.getServletContext()));
        MockHttpServletResponse response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }

    private String key(boolean admin, ApiScope... scopes) throws Exception {
        User user = admin ? createUser(uniqueName("admin"), DEFAULT_PASSWORD, true) : createUser();
        setPermission(user, PermissionType.API, true);
        loginAs(user);
        String token = apiKeyService.create(uniqueName("key"), Set.of(scopes), null).token();
        loginAs(new User());
        return token;
    }

    @Test
    void bodyIsNotReadWithoutAKey() throws Exception {
        Request request = new Request("PUT", ApiDispatcher.PREFIX + "/admin/extensions/x.jar", null, "not a jar");
        MockHttpServletResponse response = call(request);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(request.bodyRead).isFalse();
    }

    @Test
    void bodyIsNotReadWithAKeyThatIsNotValid() throws Exception {
        String token = key(false, ApiScope.READ);
        Request request = new Request("POST", ApiDispatcher.PREFIX + "/commands/none", token + "x", "{}");
        MockHttpServletResponse response = call(request);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(request.bodyRead).isFalse();
    }

    @Test
    void bodyIsReadWithAKey() throws Exception {
        Request request = new Request("POST", ApiDispatcher.PREFIX + "/commands/no-such-command", key(false, ApiScope.READ), "{}");
        MockHttpServletResponse response = call(request);

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(request.bodyRead).isTrue();
    }

    @Test
    void aQueryStringThatIsNotValidIsABadRequest() throws Exception {
        Request request = new Request("GET", ApiDispatcher.PREFIX + "/version", key(false, ApiScope.READ), "");
        request.setQueryString("a=%zz");
        MockHttpServletResponse response = call(request);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("query string");
    }

    @Test
    void pagesWithoutAKeyStillAnswer() throws Exception {
        MockHttpServletResponse response = call(new Request("GET", ApiDispatcher.PREFIX + "/openapi.json", null, ""));
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void noAuthLetsInOnlyCallsOfTheServersOwn() throws Exception {
        User admin = createUser(uniqueName("admin"), DEFAULT_PASSWORD, true);
        loginAs(new User());
        configuration.setNoAuth(true);
        configuration.setNoAuthUser(admin.getLogin());
        try {
            String path = ApiDispatcher.PREFIX + "/version";
            assertThat(noAuthCall(path, "localhost:8080", null, null)).isEqualTo(200);
            assertThat(noAuthCall(path, "localhost:8080", "http://localhost:8080", "same-origin")).isEqualTo(200);
            // a page of another site in a browser on the same machine
            assertThat(noAuthCall(path, "localhost:8080", "https://evil.example", null)).isEqualTo(401);
            assertThat(noAuthCall(path, "localhost:8080", null, "cross-site")).isEqualTo(401);
            // a name somebody else points at the machine
            assertThat(noAuthCall(path, "rebind.example:8080", null, null)).isEqualTo(401);
            assertThat(noAuthCall(path, "rebind.example:8080", "http://rebind.example:8080", "same-origin")).isEqualTo(401);
            configuration.setPublicUrl("http://rebind.example:8080");
            assertThat(noAuthCall(path, "rebind.example:8080", "http://rebind.example:8080", "same-origin")).isEqualTo(200);
        } finally {
            configuration.setNoAuth(false);
            configuration.setNoAuthUser(null);
            configuration.setPublicUrl(null);
        }
    }

    @Test
    void aKeyWorksFromAnyOrigin() throws Exception {
        Request request = new Request("GET", ApiDispatcher.PREFIX + "/version", key(false, ApiScope.READ), "");
        request.addHeader("Host", "app.example.com");
        request.addHeader("Origin", "https://other.example");
        assertThat(call(request).getStatus()).isEqualTo(200);
    }

    private int noAuthCall(String path, String host, String origin, String fetchSite) throws Exception {
        Request request = new Request("GET", path, null, "");
        request.addHeader("Host", host);
        if (origin != null) {
            request.addHeader("Origin", origin);
        }
        if (fetchSite != null) {
            request.addHeader("Sec-Fetch-Site", fetchSite);
        }
        return call(request).getStatus();
    }

    @Test
    void largeBodyOnlyForTheUploadOfAnExtensionByItsKey() throws Exception {
        String upload = ApiDispatcher.PREFIX + "/admin/extensions/x.jar";
        ApiKeyService.Principal reader = apiKeyService.authenticate(key(false, ApiScope.READ));
        ApiKeyService.Principal installer = apiKeyService.authenticate(key(true, ApiScope.EXTENSIONS));

        assertThat(ApiServlet.bodyLimit("PUT", upload, installer)).isEqualTo(ApiServlet.MAX_UPLOAD_BYTES);
        assertThat(ApiServlet.bodyLimit("PUT", upload, reader)).isEqualTo(ApiServlet.MAX_BODY_BYTES);
        assertThat(ApiServlet.bodyLimit("POST", upload, installer)).isEqualTo(ApiServlet.MAX_BODY_BYTES);
        assertThat(ApiServlet.bodyLimit("PUT", ApiDispatcher.PREFIX + "/commands/x", installer)).isEqualTo(ApiServlet.MAX_BODY_BYTES);
    }
}
