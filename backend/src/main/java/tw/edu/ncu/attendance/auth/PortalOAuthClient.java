package tw.edu.ncu.attendance.auth;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * 【步驟 3～5】負責「和 NCU Portal 講話」的類別
 *
 * OAuth 2.0 Authorization Code 流程中，網站要做三件和 Portal 有關的事，
 * 剛好對應這個類別的三個方法：
 *
 *   ① buildAuthorizationUrl  組出「Portal 登入頁」的網址，讓瀏覽器跳過去
 *   ② exchangeCodeForToken   使用者同意後 Portal 給一個 code，拿它去換 access token
 *   ③ fetchUserInfo          拿 access token 去要使用者資料
 *
 * ①是瀏覽器去 Portal；②③是「我們的後端」直接呼叫 Portal（瀏覽器看不到），
 * 所以 client secret 只會出現在②，永遠不會傳到使用者的瀏覽器。
 *
 * 官方文件：https://portal.ncu.edu.tw/about/howto （OAuth 段落）
 *          https://github.com/ncucc/portal4g-doc
 *
 * 參考實作（Node.js，同樣三步）：
 *   https://github.com/Mminniehuang/ncu-course-assistant/blob/main/backend/server.js
 *   第 27～31 行 = ①、第 38～45 行 = ②、第 48～50 行 = ③
 *   可以對照參數名稱，但它少了 state 檢查，不要照抄那部分。
 */
@Component
public class PortalOAuthClient {

    private final PortalProperties props;

    /**
     * RestClient：Spring Boot 3.2 之後內建的 HTTP 用戶端，用來呼叫別人的 API。
     * 用法像這樣串起來：restClient.post().uri(...).header(...).body(...).retrieve().body(某類別.class)
     */
    private final RestClient restClient;

    public PortalOAuthClient(PortalProperties props, RestClient.Builder restClientBuilder) {
        this.props = props;
        this.restClient = restClientBuilder.build();
    }

    /**
     * ① 組出導向 Portal 的授權網址
     *
     * 結果長得像：
     *   https://portal.ncu.edu.tw/oauth2/authorization
     *     ?response_type=code
     *     &client_id=你的ID
     *     &redirect_uri=http://localhost:8080/auth/callback
     *     &scope=identifier chinese-name student-id ...   ← 用「空白」隔開（Portal 文件規定）
     *     &state=一串隨機字
     *
     * @param state 防偽用的隨機字串（由 AuthController 產生並存進 Session）
     * @return 完整網址字串
     */
    public String buildAuthorizationUrl(String state) {
        // encode() 會把空白、斜線等特殊字元轉成 %20、%2F；
        // 不 encode 的話，redirect_uri 裡的 :// 會讓網址壞掉
        return UriComponentsBuilder.fromUriString(props.authorizationUri())
                .queryParam("response_type", "code")
                .queryParam("client_id", props.clientId())
                .queryParam("redirect_uri", props.redirectUri())
                .queryParam("scope", String.join(" ", props.scopes()))
                .queryParam("state", state)
                .encode()
                .toUriString();
    }

    /**
     * ② 用 authorization code 換 access token
     *
     * 依 Portal 文件：
     *   - POST 到 props.tokenUri()
     *   - Client ID / Secret 用 HTTP Basic 認證送（不是放在 body）
     *   - 一定要加 header：Accept: application/json
     * 依 OAuth 2.0 標準（RFC 6749 4.1.3）：
     *   - body 用表單格式（Content-Type: application/x-www-form-urlencoded）
     *   - 欄位：grant_type=authorization_code、code=收到的code、redirect_uri=和①一樣的網址
     * 參考專案（server.js 第 38～45 行）就是這樣送的：表單 + Basic Auth。
     * 它沒有手動加 Accept，是因為 Node 的 axios 預設就會送 Accept: application/json；
     * Java 的 RestClient 不會自動加，所以我們照文件自己加。
     *
     * @param code Portal 導回 /auth/callback 時網址上的 code 參數
     * @return token 回應（裡面的 accessToken 下一步要用）
     */
    public PortalTokenResponse exchangeCodeForToken(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", props.redirectUri());

        // Portal 回 4xx/5xx 時 retrieve() 會丟 RestClientResponseException，交給 AuthController 統一處理
        PortalTokenResponse token = restClient.post()
                .uri(props.tokenUri())
                .headers(h -> h.setBasicAuth(props.clientId(), props.clientSecret()))
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(PortalTokenResponse.class);
        if (token == null || token.accessToken() == null || token.accessToken().isBlank()) {
            throw new RestClientException("Portal token 回應沒有 access_token");
        }
        return token;
    }

    /**
     * ③ 用 access token 取得登入者資料
     *
     * GET props.userInfoUri()，header 加上：
     *   Authorization: Bearer <accessToken>
     *   Accept: application/json
     * （Portal 文件沒寫 token 怎麼帶；Bearer header 是 OAuth 標準作法，
     *   電算中心範例用的 Spring Security 預設如此，參考專案 server.js 第 49 行也是這樣帶）
     *
     * @return 使用者資料。使用者拒絕的欄位會是 null
     */
    public PortalUserInfo fetchUserInfo(String accessToken) {
        // ⚠ 回應含個資（姓名、學號），不要印到 log
        PortalUserInfo info = restClient.get()
                .uri(props.userInfoUri())
                .headers(h -> h.setBearerAuth(accessToken))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(PortalUserInfo.class);
        if (info == null) {
            throw new RestClientException("Portal 使用者資料回應是空的");
        }
        return info;
    }
}
