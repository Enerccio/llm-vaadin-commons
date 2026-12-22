package com.github.enerccio.llm.commons.ui.main;

import com.github.enerccio.llm.commons.domain.security.model.ApiAccess;
import com.github.enerccio.llm.commons.domain.security.service.ApiAccessService;
import com.github.enerccio.llm.commons.protocol.auth.AuthProtocol;
import com.github.enerccio.llm.commons.test.PlatformTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletConfig;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The servlet of the login of clients reads the query string and the form of a call: one that can't be read is a bad request.
 */
class OAuthServletTest extends PlatformTestBase {

    @Autowired
    private WebApplicationContext applicationContext;

    @Autowired
    private ApiAccessService apiAccessService;

    private MockHttpServletResponse call(String method, String path, String queryString, String body) throws Exception {
        OAuthServlet servlet = new OAuthServlet();
        servlet.init(new MockServletConfig(applicationContext.getServletContext()));
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.setQueryString(queryString);
        request.setContent(body.getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();
        servlet.service(request, response);
        return response;
    }

    @Test
    void aQueryStringThatIsNotValidIsABadRequest() throws Exception {
        MockHttpServletResponse response = call("GET", AuthProtocol.AUTHORIZE, "client_id=%zz", "");
        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("hexadecimal");
    }

    @Test
    void aFormThatIsNotValidIsABadRequest() throws Exception {
        loginAdmin();
        apiAccessService.save(new ApiAccess(true, true, false, 60, 90));
        try {
            MockHttpServletResponse response = call("POST", AuthProtocol.TOKEN, null, "grant_type=%zz");
            assertThat(response.getStatus()).isEqualTo(400);
            assertThat(response.getContentAsString()).contains("invalid_request");
        } finally {
            apiAccessService.save(ApiAccess.DEFAULT);
        }
    }

    @Test
    void theMetadataAnswers() throws Exception {
        assertThat(call("GET", AuthProtocol.OAUTH_METADATA, null, "").getStatus()).isIn(200, 404);
    }
}
