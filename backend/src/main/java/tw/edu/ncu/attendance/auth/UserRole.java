package tw.edu.ncu.attendance.auth;

/**
 * 登入者在本系統的角色。這個檔案已經完成。
 *
 * Portal 不會直接告訴你「這個人是老師」，要自己從資料判斷（見 RoleResolver）。
 */
public enum UserRole {
    /** 學生：看到「我的課程」並可以簽到。 */
    STUDENT,
    /** 老師：看到「我的授課課程」並可以開關點名、管理名單。 */
    TEACHER
}
