package tw.edu.ncu.attendance.auth;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 【步驟 1】Portal 的設定值
 *
 * 把 application.properties 裡 portal.xxx 的值綁定到這個 record。
 * Spring 會自動把「kebab-case」轉成「camelCase」：
 *   portal.client-id            → clientId
 *   portal.authorization-uri    → authorizationUri
 *   portal.scopes=a,b,c         → List.of("a", "b", "c")
 *
 * 這個檔案已經完成。要用的地方在建構子注入它就好，例如：
 *   public PortalOAuthClient(PortalProperties props) { this.props = props; }
 */
@ConfigurationProperties(prefix = "portal")
public record PortalProperties(
        String clientId,
        String clientSecret,
        String authorizationUri,
        String tokenUri,
        String userInfoUri,
        String redirectUri,
        List<String> scopes,
        String afterLoginRedirect,
        boolean demoLoginEnabled
) {
    /** 有沒有設定 client id / secret。沒有的話只能用本機展示登入。 */
    public boolean isConfigured() {
        return clientId != null && !clientId.isBlank()
                && clientSecret != null && !clientSecret.isBlank();
    }
}
