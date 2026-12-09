package tw.edu.ncu.attendance.auth;

import java.io.Serializable;
import java.util.Optional;
import java.util.Set;

import jakarta.servlet.http.HttpSession;

/**
 * 【步驟 7】登入成功後存在 Session 裡的「目前使用者」
 *
 * 為什麼不直接把 PortalUserInfo 存進 Session？
 *   1. PortalUserInfo 是「Portal 的格式」，CurrentUser 是「我們系統的格式」。
 *      之後換成別的登入方式（例如本機展示登入），只要產生 CurrentUser 就好，其他程式都不用改。
 *   2. 只留需要的欄位，不把不必要的個資（email、身分證…）放在記憶體裡。
 *
 * Serializable：Session 有時會被寫到硬碟，放進去的物件要能序列化。
 *
 * 對應 UML：Student.getStudentId() 用的學號就是這裡的 studentId。
 *
 * @param portalId   Portal 的 id（64 位元整數，同一個人永遠一樣，適合當資料庫外鍵）
 * @param identifier Portal 帳號
 * @param name       中文姓名（使用者拒絕提供時可能是 null）
 * @param studentId  學號（老師是 null）
 * @param roles      角色。用 Set 是因為有人同時是學生又是教職員（例如兼任助理）
 */
public record CurrentUser(
        Long portalId,
        String identifier,
        String name,
        String studentId,
        Set<UserRole> roles
) implements Serializable {

    /** Session 裡存放 CurrentUser 用的 key。 */
    public static final String SESSION_KEY = "CURRENT_USER";

    /** 從 Session 取出目前登入者；沒有 Session 或還沒登入時回傳 empty。 */
    public static Optional<CurrentUser> from(HttpSession session) {
        if (session == null) {
            return Optional.empty();
        }
        return session.getAttribute(SESSION_KEY) instanceof CurrentUser user
                ? Optional.of(user)
                : Optional.empty();
    }

    public boolean isStudent() {
        return roles.contains(UserRole.STUDENT);
    }

    public boolean isTeacher() {
        return roles.contains(UserRole.TEACHER);
    }
}
