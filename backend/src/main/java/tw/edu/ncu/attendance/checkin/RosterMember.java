package tw.edu.ncu.attendance.checkin;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/**
 * 修課名單上的一位學生（CourseRoster 的一部分，沒有自己的識別碼）。
 *
 * 移出課程不刪除資料，只記下移出時間：已開過的場次與出席紀錄都保留，之後也可以復原。
 * 學生不另外存成資料表（見 Student），姓名只是名單上的顯示資料，來自教師輸入或匯入的檔案。
 */
@Embeddable
public class RosterMember {

    @Column(name = "student_id", nullable = false, length = 20)
    private String studentId;

    @Column(name = "student_name", length = 50)
    private String name;

    /** null 表示目前在名單上。 */
    @Column(name = "removed_at")
    private LocalDateTime removedAt;

    protected RosterMember() {
        // JPA 需要
    }

    RosterMember(String studentId, String name) {
        this.studentId = studentId;
        this.name = name;
    }

    public boolean isActive() {
        return removedAt == null;
    }

    void remove(LocalDateTime now) {
        if (removedAt == null) {
            removedAt = now;
        }
    }

    void restore() {
        removedAt = null;
    }

    void rename(String newName) {
        if (newName != null && !newName.isBlank()) {
            name = newName;
        }
    }

    public String getStudentId() { return studentId; }
    public String getName() { return name; }
    public LocalDateTime getRemovedAt() { return removedAt; }
}
