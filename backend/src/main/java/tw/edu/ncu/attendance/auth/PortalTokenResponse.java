package tw.edu.ncu.attendance.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * 【步驟 4 會用到】Token 端點回傳的 JSON
 *
 * OAuth 2.0 標準（RFC 6749 第 5.1 節）規定回應長這樣：
 *   {
 *     "access_token": "xxxxx",
 *     "token_type": "bearer",
 *     "expires_in": 3600,
 *     "refresh_token": "yyyyy"   ← 可能有、可能沒有
 *   }
 *
 * Portal 文件沒有列出回應欄位，以上是標準格式。
 * 參考專案 Mminniehuang/ncu-course-assistant（backend/server.js 第 49 行）讀的是
 * tokenRes.data.access_token → access_token 這個名稱可以確定。
 * 其他欄位（expires_in、refresh_token）有沒有，第一次呼叫時印出原始 JSON 確認。
 *
 * @JsonProperty：JSON 是 snake_case（access_token），Java 是 camelCase（accessToken），
 *                 用這個標註告訴 Jackson 怎麼對應。
 * @JsonIgnoreProperties(ignoreUnknown = true)：JSON 多出來的欄位直接忽略，不要報錯。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PortalTokenResponse(
        @JsonProperty("access_token") String accessToken,
        @JsonProperty("token_type") String tokenType,
        @JsonProperty("expires_in") Long expiresIn,
        @JsonProperty("refresh_token") String refreshToken
) {
}
