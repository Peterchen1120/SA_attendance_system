package tw.edu.ncu.attendance.checkin;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

/**
 * 課程（UC-01 以外的支援類別）。
 *
 * UC-01 本身用不到課程，但「我的課程」卡片要顯示課名與授課教師，
 * 教師開放點名時也要帶入課程的預設教室，所以實作上需要這個類別。
 * 是否畫進類別圖，見 docs/model-class-log.md。
 */
@Entity
public class Course {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long courseId;

    @Column(nullable = false)
    private String name;

    /** 授課教師的 Portal 帳號（CurrentUser.identifier），用來檢查只有授課教師能開關點名。 */
    @Column(nullable = false)
    private String teacherIdentifier;

    private String teacherName;

    /** 預設教室：開放點名時帶入，教師可改成當次實際教室（D5）。 */
    private String defaultClassroomName;
    private Double defaultClassroomLatitude;
    private Double defaultClassroomLongitude;

    /** 上課時間，只用來顯示，例如「週三 2–4 節」。 */
    private String schedule;

    /** 學期，例如「115 學年度上學期」。 */
    private String term;

    /** 封存時間；null 表示仍在進行。封存後不能再開啟點名，也不能修改名單。 */
    private LocalDateTime archivedAt;

    protected Course() {
        // JPA 需要
    }

    public Course(String name, String teacherIdentifier, String teacherName,
                  String defaultClassroomName, Double defaultClassroomLatitude, Double defaultClassroomLongitude) {
        this.name = name;
        this.teacherIdentifier = teacherIdentifier;
        this.teacherName = teacherName;
        this.defaultClassroomName = defaultClassroomName;
        this.defaultClassroomLatitude = defaultClassroomLatitude;
        this.defaultClassroomLongitude = defaultClassroomLongitude;
    }

    public Course(String name, String teacherIdentifier, String teacherName,
                  String defaultClassroomName, Double defaultClassroomLatitude, Double defaultClassroomLongitude,
                  String schedule, String term) {
        this(name, teacherIdentifier, teacherName, defaultClassroomName, defaultClassroomLatitude, defaultClassroomLongitude);
        this.schedule = schedule;
        this.term = term;
    }

    /** 依日期算出學年度與學期：8 月到隔年 1 月是上學期，2 月到 7 月是下學期。 */
    public static String termOf(java.time.LocalDate date) {
        int month = date.getMonthValue();
        int rocYear = date.getYear() - 1911;
        if (month >= 8) {
            return rocYear + " 學年度上學期";
        }
        if (month == 1) {
            return (rocYear - 1) + " 學年度上學期";
        }
        return (rocYear - 1) + " 學年度下學期";
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    public void archive(LocalDateTime now) {
        if (archivedAt == null) {
            archivedAt = now;
        }
    }

    public boolean isTaughtBy(String identifier) {
        return teacherIdentifier.equals(identifier);
    }

    public Long getCourseId() { return courseId; }
    public String getName() { return name; }
    public String getTeacherName() { return teacherName; }
    public String getDefaultClassroomName() { return defaultClassroomName; }
    public Double getDefaultClassroomLatitude() { return defaultClassroomLatitude; }
    public Double getDefaultClassroomLongitude() { return defaultClassroomLongitude; }
    public String getSchedule() { return schedule; }
    public String getTerm() { return term; }
    public LocalDateTime getArchivedAt() { return archivedAt; }
}
