package tw.edu.ncu.attendance.auth;

import java.util.EnumSet;
import java.util.Set;

import org.springframework.stereotype.Component;

/**
 * 【步驟 6】從 Portal 資料判斷使用者是學生還是老師
 *
 * Portal 沒有「角色」欄位，只能看回傳了哪些資料：
 *   - 有 academyRecords（學籍）→ 學生
 *   - 有 facultyRecords（教職員資料）→ 教職員
 *
 * ⚠ 「教職員」不等於「老師」：行政人員、約聘助理也有 facultyRecords。
 *   facultyRecords 裡有 occupation（職稱）、emTypeNo（人員類別代碼）等欄位，
 *   代碼意思可以查 Portal 的代碼表 API（/apis/ncu/titles、/apis/ncu/emTypes）。
 *   專題階段可以先「有教職員資料就當老師」，在報告的待確認事項寫清楚這個簡化。
 *
 * 這是組內要決定的規則，寫成獨立的類別，之後改規則只改這裡。
 */
@Component
public class RoleResolver {

    /**
     * @return 這個使用者的角色。兩種資料都沒有（例如校友）時回傳空集合 → 不允許登入。
     */
    public Set<UserRole> resolve(PortalUserInfo info) {
        Set<UserRole> roles = EnumSet.noneOf(UserRole.class);
        // 學生還要有學號，否則無法對應修課名單
        if (info.hasAcademyRecords() && info.studentId() != null && !info.studentId().isBlank()) {
            roles.add(UserRole.STUDENT);
        }
        // 專題階段的簡化：有教職員資料就當老師（未檢查 occupation 是否為教師類職稱）
        if (info.hasFacultyRecords()) {
            roles.add(UserRole.TEACHER);
        }
        return roles;
    }
}
