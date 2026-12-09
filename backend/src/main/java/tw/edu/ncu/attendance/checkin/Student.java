package tw.edu.ncu.attendance.checkin;

import java.util.Objects;

import tw.edu.ncu.attendance.auth.CurrentUser;

/**
 * CRC 1：Student（entity）
 *
 * 透過 NCU Portal 登入、提交簽到的學生。UC-01 只需要學號，所以學號直接來自登入資訊，
 * 不另外存成資料表；出席紀錄以 studentId 欄位關聯到學生。
 */
public final class Student {

    private final String studentId;

    private Student(String studentId) {
        this.studentId = Objects.requireNonNull(studentId);
    }

    /** 由登入資訊產生。不是學生或沒有學號時回傳 null。 */
    public static Student from(CurrentUser user) {
        if (user == null || !user.isStudent() || user.studentId() == null || user.studentId().isBlank()) {
            return null;
        }
        return new Student(user.studentId());
    }

    /** 展示資料用：直接以學號建立（不經過登入）。 */
    static Student ofId(String studentId) {
        return new Student(studentId);
    }

    public String getStudentId() {
        return studentId;
    }
}
