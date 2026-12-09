package tw.edu.ncu.attendance.auth;

import java.net.URI;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientException;

/**
 * 【步驟 2～8】登入相關的網址（對應 spec 第 17 頁的後端契約）
 *
 *   GET  /auth/login      按「以中大 Portal 登入」時來這裡 → 轉到 Portal
 *   GET  /auth/callback   Portal 登入完把使用者送回這裡 → 換 token、拿資料、建立登入狀態
 *   GET  /auth/me         前端問「現在是誰登入？」→ 回傳 CurrentUser（沒登入回 401）
 *   POST /auth/logout     登出 → 清掉 Session
 *
 * 整個流程（瀏覽器的角度）：
 *
 *   瀏覽器 ──GET /auth/login──▶ 我們的後端
 *          ◀──302 轉址到 Portal──
 *   瀏覽器 ──────────────────▶ Portal（使用者輸入帳密、按同意）
 *          ◀──302 轉址到 /auth/callback?code=xxx&state=yyy──
 *   瀏覽器 ──GET /auth/callback?code=xxx&state=yyy──▶ 我們的後端
 *                               後端 ──code──▶ Portal  換 token（②）
 *                               後端 ──token─▶ Portal  拿資料（③）
 *          ◀──302 轉址回首頁（已登入）──
 *
 * HttpSession：伺服器幫每個瀏覽器記東西的地方（靠 cookie 裡的 JSESSIONID 辨認是哪個瀏覽器）。
 * 在方法參數寫 HttpSession session，Spring 會自動給你。
 */
@RestController
@RequestMapping("/auth")
public class AuthController {

    /** Session 裡存 state 用的 key。 */
    static final String STATE_KEY = "OAUTH_STATE";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final PortalProperties props;
    private final PortalOAuthClient portal;
    private final RoleResolver roleResolver;

    public AuthController(PortalProperties props, PortalOAuthClient portal, RoleResolver roleResolver) {
        this.props = props;
        this.portal = portal;
        this.roleResolver = roleResolver;
    }

    /**
     * 【步驟 2】開始登入：產生 state，把瀏覽器轉到 Portal。
     *
     * 為什麼要 state？
     *   防止 CSRF：壞人可以做一個連結，讓你的瀏覽器帶著「壞人的 code」來 /auth/callback，
     *   結果你登入成壞人的帳號。我們在出發前先產生一串只有自己知道的隨機字，
     *   回來時比對一樣才接受。
     */
    @GetMapping("/login")
    public ResponseEntity<?> login(HttpSession session) {
        if (!props.isConfigured()) {
            // 還沒申請到 client id：說明原因，並告訴前端可以改用本機展示登入
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                    "error", "PORTAL_NOT_CONFIGURED",
                    "message", "尚未設定 Portal client id / secret，請改用本機展示登入 /auth/demo-login"));
        }
        // SecureRandom 產生的隨機值猜不到（Math.random() 可以被猜到）
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        session.setAttribute(STATE_KEY, state);
        return redirect(portal.buildAuthorizationUrl(state));
    }

    /**
     * 【步驟 3～7】Portal 登入完回到這裡。
     *
     * 網址可能是：
     *   成功：/auth/callback?code=xxx&state=yyy
     *   失敗：/auth/callback?error=access_denied&state=yyy   （使用者按「拒絕」）
     * 所以 code、error 都設成 required = false。
     */
    @GetMapping("/callback")
    public ResponseEntity<Void> callback(
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String error,
            HttpServletRequest request) {
        HttpSession session = request.getSession(true);

        // 【B】驗證 state：拿出來立刻刪掉（只能用一次）
        Object expectedState = session.getAttribute(STATE_KEY);
        session.removeAttribute(STATE_KEY);
        if (expectedState == null || state == null || !expectedState.equals(state)) {
            return ResponseEntity.badRequest().build();
        }

        // 【A】使用者在 Portal 按「拒絕」→ 回登入失敗頁，可以重新登入
        if (error != null || code == null || code.isBlank()) {
            return redirect(loginFailedUrl());
        }

        CurrentUser currentUser;
        try {
            // 【C】【D】換 token、拿資料。access token 用完就丟，不存
            PortalTokenResponse token = portal.exchangeCodeForToken(code);
            PortalUserInfo info = portal.fetchUserInfo(token.accessToken());

            // 【E】判斷角色。兩種資料都沒有（例如校友）→ 不允許登入
            Set<UserRole> roles = roleResolver.resolve(info);
            if (roles.isEmpty()) {
                return redirect(loginFailedUrl());
            }

            // 只留本系統需要的欄位
            currentUser = new CurrentUser(
                    info.id(),
                    info.identifier(),
                    info.chineseName(),
                    roles.contains(UserRole.STUDENT) ? info.studentId() : null,
                    roles);
        } catch (RestClientException e) {
            // 不把錯誤細節顯示給使用者，只記在 log（不含個資）
            log.warn("Portal 登入失敗：{}", e.getClass().getSimpleName());
            return redirect(loginFailedUrl());
        }

        // 【F】防 Session 固定攻擊：登入成功時換一個新的 session id
        request.changeSessionId();
        session.setAttribute(CurrentUser.SESSION_KEY, currentUser);

        // 【H】導回前端
        return redirect(props.afterLoginRedirect());
    }

    /**
     * 【步驟 8】前端用來問「現在誰登入」。
     * 前端拿到 roles 後決定顯示學生的「我的課程」還是老師的「我的授課課程」。
     */
    @GetMapping("/me")
    public ResponseEntity<CurrentUser> me(HttpSession session) {
        return CurrentUser.from(session)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.UNAUTHORIZED).build());
    }

    /**
     * 【步驟 8】登出：清掉本系統的 Session。
     *
     * 注意：這只登出「我們的網站」，使用者在 Portal 還是登入狀態。
     * Portal 有 https://portal.ncu.edu.tw/logout，但文件沒說明 OAuth 應用程式能不能用，
     * 專題階段只做本系統登出即可。
     */
    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(HttpSession session) {
        session.invalidate();
        return ResponseEntity.ok(Map.of("status", "LOGGED_OUT"));
    }

    private String loginFailedUrl() {
        return props.afterLoginRedirect() + "#login-fail";
    }

    static ResponseEntity<Void> redirect(String url) {
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url)).build();
    }
}
