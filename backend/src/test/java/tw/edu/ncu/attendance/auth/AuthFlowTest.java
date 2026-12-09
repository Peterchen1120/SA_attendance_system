package tw.edu.ncu.attendance.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClientException;

/** 登入流程：state 檢查、callback、/auth/me、登出、展示登入。Portal 本身以假物件代替。 */
@SpringBootTest(properties = "portal.demo-login-enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean PortalOAuthClient portal;

    @Test
    void loginStoresStateAndRedirectsToPortal() throws Exception {
        when(portal.buildAuthorizationUrl(anyString())).thenAnswer(i -> "https://portal.example/auth?state=" + i.getArgument(0));
        MockHttpSession session = new MockHttpSession();

        mvc.perform(get("/auth/login").session(session))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("https://portal.example/auth?state=")));
        String state = (String) session.getAttribute(AuthController.STATE_KEY);
        assertThat(state).hasSizeGreaterThanOrEqualTo(40);
    }

    @Test
    void callbackWithWrongStateIsRejected() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(AuthController.STATE_KEY, "expected");
        mvc.perform(get("/auth/callback").param("code", "c").param("state", "forged").session(session))
                .andExpect(status().isBadRequest());
        assertThat(session.getAttribute(AuthController.STATE_KEY)).isNull();   // 只能用一次
    }

    @Test
    void callbackLogsStudentIn() throws Exception {
        when(portal.exchangeCodeForToken("good-code")).thenReturn(new PortalTokenResponse("tok", "bearer", 3600L, null));
        when(portal.fetchUserInfo("tok")).thenReturn(new PortalUserInfo(42L, "113403001", "王小明", "113403001", null,
                json.readTree("{\"name\":\"資管系\",\"grad\":\"3\"}"), null));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(AuthController.STATE_KEY, "s1");

        mvc.perform(get("/auth/callback").param("code", "good-code").param("state", "s1").session(session))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/"));
        mvc.perform(get("/auth/me").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentId").value("113403001"))
                .andExpect(jsonPath("$.roles[0]").value("STUDENT"));
    }

    @Test
    void callbackForUserWithoutRolesFails() throws Exception {
        when(portal.exchangeCodeForToken("c")).thenReturn(new PortalTokenResponse("tok", "bearer", 3600L, null));
        when(portal.fetchUserInfo("tok")).thenReturn(new PortalUserInfo(7L, "alumni", "校友", null, null, null, null));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(AuthController.STATE_KEY, "s");

        mvc.perform(get("/auth/callback").param("code", "c").param("state", "s").session(session))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/#login-fail"));
        mvc.perform(get("/auth/me").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void callbackWhenPortalFailsGoesToLoginFailed() throws Exception {
        when(portal.exchangeCodeForToken("c")).thenThrow(new RestClientException("boom"));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(AuthController.STATE_KEY, "s");
        mvc.perform(get("/auth/callback").param("code", "c").param("state", "s").session(session))
                .andExpect(header().string("Location", "/#login-fail"));
    }

    @Test
    void userDeniedOnPortalGoesToLoginFailed() throws Exception {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(AuthController.STATE_KEY, "s");
        mvc.perform(get("/auth/callback").param("error", "access_denied").param("state", "s").session(session))
                .andExpect(header().string("Location", "/#login-fail"));
    }

    @Test
    void demoLoginAndLogout() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/auth/demo-login").param("as", "teacher").session(session)).andExpect(status().isFound());
        mvc.perform(get("/auth/me").session(session))
                .andExpect(jsonPath("$.name").value("陳老師"))
                .andExpect(jsonPath("$.teacher").value(true));
        mvc.perform(post("/auth/logout").session(session)).andExpect(status().isOk());
        assertThat(session.isInvalid()).isTrue();
        mvc.perform(get("/auth/demo-login").param("as", "hacker")).andExpect(status().isBadRequest());
    }
}
