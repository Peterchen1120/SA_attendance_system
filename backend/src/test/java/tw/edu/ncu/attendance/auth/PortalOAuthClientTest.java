package tw.edu.ncu.attendance.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

/** PortalOAuthClient 送出的請求格式（Portal 以 MockRestServiceServer 代替）。 */
class PortalOAuthClientTest {

    PortalProperties props = new PortalProperties("cid", "secret",
            "https://portal.ncu.edu.tw/oauth2/authorization",
            "https://portal.ncu.edu.tw/oauth2/token",
            "https://portal.ncu.edu.tw/apis/oauth/v1/info",
            "http://localhost:8080/auth/callback",
            List.of("identifier", "student-id"), "/", false);

    MockRestServiceServer server;
    PortalOAuthClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new PortalOAuthClient(props, builder);
    }

    @Test
    void authorizationUrlIsEncoded() {
        String url = client.buildAuthorizationUrl("abc");
        assertThat(url).startsWith("https://portal.ncu.edu.tw/oauth2/authorization?response_type=code")
                .contains("client_id=cid")
                .contains("redirect_uri=http://localhost:8080/auth/callback")
                .contains("scope=identifier%20student-id")
                .contains("state=abc");
    }

    @Test
    void tokenRequestUsesBasicAuthAndForm() {
        String basic = "Basic " + Base64.getEncoder().encodeToString("cid:secret".getBytes());
        server.expect(requestTo(props.tokenUri()))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", basic))
                .andExpect(header("Accept", MediaType.APPLICATION_JSON_VALUE))
                .andExpect(content().formDataContains(java.util.Map.of(
                        "grant_type", "authorization_code", "code", "xyz",
                        "redirect_uri", "http://localhost:8080/auth/callback")))
                .andRespond(withSuccess("{\"access_token\":\"tok\",\"token_type\":\"bearer\"}", MediaType.APPLICATION_JSON));

        assertThat(client.exchangeCodeForToken("xyz").accessToken()).isEqualTo("tok");
        server.verify();
    }

    @Test
    void userInfoUsesBearerToken() {
        server.expect(requestTo(props.userInfoUri()))
                .andExpect(header("Authorization", "Bearer tok"))
                .andRespond(withSuccess("{\"id\":1,\"studentId\":\"113403001\",\"academyRecords\":{\"name\":\"資管系\"},"
                        + "\"facultyRecords\":[]}", MediaType.APPLICATION_JSON));

        PortalUserInfo info = client.fetchUserInfo("tok");
        assertThat(info.studentId()).isEqualTo("113403001");
        assertThat(info.hasAcademyRecords()).isTrue();
        assertThat(info.hasFacultyRecords()).isFalse();   // 空陣列不算
        assertThat(new RoleResolver().resolve(info)).containsExactly(UserRole.STUDENT);
    }
}
