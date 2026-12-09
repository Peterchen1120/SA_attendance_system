package tw.edu.ncu.attendance.checkin;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

/**
 * CRC 3：AttendanceRecord（entity）
 *
 * 一位學生在某個場次的一次成功簽到。
 * - (session_id, student_id) 設 unique：同一學生同一場次最多一筆，兩筆同時送出也擋得住（8b）。
 * - 依附場次（D4）：場次刪除時，資料庫自動一起刪除（ON DELETE CASCADE）。
 * - 建立後不提供任何修改方法，原始簽到時間不會被覆寫。
 */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(
        name = "uk_attendance_record_session_student",
        columnNames = {"session_id", "student_id"}))
public class AttendanceRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long recordId;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private AttendanceSession session;

    @Column(name = "student_id", nullable = false)
    private String studentId;

    @Column(nullable = false)
    private LocalDateTime checkedInAt;

    protected AttendanceRecord() {
        // JPA 需要
    }

    AttendanceRecord(AttendanceSession session, Student student, LocalDateTime checkedInAt) {
        this.session = session;
        this.studentId = student.getStudentId();
        this.checkedInAt = checkedInAt;
    }

    public String getStudentId() { return studentId; }

    /** 原始簽到時間。 */
    public LocalDateTime getCheckedInAt() { return checkedInAt; }
}
