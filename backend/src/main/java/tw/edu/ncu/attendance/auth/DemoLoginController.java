package tw.edu.ncu.attendance.auth;

import java.util.Map;
import java.util.Set;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 【步驟 9】本機展示登入（拿不到 Portal client id 時用）
 *
 * spec 第 18 頁：「若缺開發憑證，可提供明確區隔的本機展示登入，並標示實際 Portal 串接的驗證狀態」。
 *
 *   GET /auth/demo-login?as=student    以假學生登入（王小明，在展示課程名單上）
 *   GET /auth/demo-login?as=student2   第二位假學生（林小美，在展示課程名單上）
 *   GET /auth/demo-login?as=outsider   不在任何名單上的假學生（展示「不具簽到資格」）
 *   GET /auth/demo-login?as=teacher    以假老師登入
 *
 * 好處：它和 /auth/callback 最後都只是「產生 CurrentUser 放進 Session」，
 * 所以其他功能（簽到、點名表）完全不用管使用者是怎麼登入的。
 * 建議「先寫這個」，讓組員可以先做其他功能，Portal 串接再慢慢弄。
 *
 * ⚠ 正式上線時 portal.demo-login-enabled 一定要設 false，否則任何人都能冒充老師。
 */
@RestController
@RequestMapping("/auth")
public class DemoLoginController {

    private final PortalProperties props;

    public DemoLoginController(PortalProperties props) {
        this.props = props;
    }

    /**
     * 登入頁用來決定要顯示哪些登入按鈕：
     *   portalConfigured  有沒有設定 Portal client id（沒有的話 Portal 登入會失敗）
     *   demoLoginEnabled  能不能用本機展示登入
     */
    @GetMapping("/options")
    public Map<String, Boolean> options() {
        return Map.of(
                "portalConfigured", props.isConfigured(),
                "demoLoginEnabled", props.demoLoginEnabled());
    }

    @GetMapping("/demo-login")
    public ResponseEntity<Void> demoLogin(@RequestParam("as") String as, HttpServletRequest request) {
        if (!props.demoLoginEnabled()) {
            return ResponseEntity.notFound().build();   // 假裝這個網址不存在
        }
        // 假資料的 portalId 用負數，避免和真的 Portal id 撞號
        CurrentUser user = switch (as) {
            case "student" -> DEMO_STUDENT;
            case "student2" -> DEMO_STUDENT_2;
            case "outsider" -> DEMO_OUTSIDER;
            case "teacher" -> DEMO_TEACHER;
            default -> null;
        };
        if (user == null) {
            return ResponseEntity.badRequest().build();
        }
        HttpSession session = request.getSession(true);
        request.changeSessionId();
        session.setAttribute(CurrentUser.SESSION_KEY, user);
        return AuthController.redirect(props.afterLoginRedirect());
    }

    /** 展示用帳號。學號要和 DemoDataLoader 建立的修課名單一致。 */
    public static final CurrentUser DEMO_STUDENT =
            new CurrentUser(-1L, "demo-student", "王小明", "113403001", Set.of(UserRole.STUDENT));
    public static final CurrentUser DEMO_STUDENT_2 =
            new CurrentUser(-3L, "demo-student2", "林小美", "113403002", Set.of(UserRole.STUDENT));
    /** 不在任何修課名單上的學生，用來展示「不具簽到資格」。 */
    public static final CurrentUser DEMO_OUTSIDER =
            new CurrentUser(-4L, "demo-outsider", "李旁聽", "113409999", Set.of(UserRole.STUDENT));
    public static final CurrentUser DEMO_TEACHER =
            new CurrentUser(-2L, "demo-teacher", "陳老師", null, Set.of(UserRole.TEACHER));
}
