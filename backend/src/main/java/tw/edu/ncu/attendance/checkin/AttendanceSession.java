package tw.edu.ncu.attendance.checkin;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;

/**
 * CRC 2：AttendanceSession（entity）
 *
 * 一次點名場次。保存狀態、本次教室與定位門檻，並負責判斷一次簽到能不能成立。
 *
 * - 狀態只有 OPEN、CLOSED（D2）：建立就是開放；作廢就是刪除整個場次，出席紀錄一起刪除（D4）。
 * - 教室名稱與座標在開放時存到場次上（D5）：每場的教室可能不同，已發生場次的判斷依據也不會跟著課程設定改變。
 *   座標是教室所在館舍的中心點（data/ncu-buildings.json）。
 */
@Entity
public class AttendanceSession {

    /** 地球平均半徑（公尺），Haversine 公式用。 */
    private static final double EARTH_RADIUS_METERS = 6_371_000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long sessionId;

    @ManyToOne(optional = false)
    @JoinColumn(name = "roster_id", nullable = false)
    private CourseRoster roster;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SessionStatus status;

    @Column(nullable = false)
    private String classroomName;
    private double classroomLatitude;
    private double classroomLongitude;
    private double allowedRadiusMeters;
    private double maxAccuracyMeters;

    @Column(nullable = false)
    private LocalDateTime openedAt;

    @OneToMany(mappedBy = "session", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<AttendanceRecord> records = new ArrayList<>();

    /**
     * 開放時的名單快照（學號）。只用來顯示點名表：當次不在名單上的學生顯示「—」（不適用），
     * 之後名單再怎麼變，已發生場次的應到名單都不會變。簽到資格仍由 isEligible 查名單（D6 保證兩者相同）。
     */
    @ElementCollection
    @CollectionTable(name = "session_expected_student", joinColumns = @JoinColumn(name = "session_id"))
    @Column(name = "student_id", nullable = false, length = 20)
    private Set<String> expectedStudentIds = new HashSet<>();

    protected AttendanceSession() {
        // JPA 需要
    }

    /** 教師開始點名：建立一個 OPEN 的場次（狀態機圖的 open()）。 */
    public static AttendanceSession open(CourseRoster roster, String classroomName,
                                         double classroomLatitude, double classroomLongitude,
                                         double allowedRadiusMeters, double maxAccuracyMeters,
                                         LocalDateTime openedAt) {
        AttendanceSession s = new AttendanceSession();
        s.roster = Objects.requireNonNull(roster);
        s.status = SessionStatus.OPEN;
        s.classroomName = Objects.requireNonNull(classroomName);
        s.classroomLatitude = classroomLatitude;
        s.classroomLongitude = classroomLongitude;
        s.allowedRadiusMeters = allowedRadiusMeters;
        s.maxAccuracyMeters = maxAccuracyMeters;
        s.openedAt = openedAt.truncatedTo(ChronoUnit.SECONDS);
        s.expectedStudentIds = new HashSet<>(roster.activeStudentIds());
        return s;
    }

    /** 目前是否開放簽到。 */
    public boolean isOpen() {
        return status == SessionStatus.OPEN;
    }

    /** 教師結束點名（狀態機圖的 close()）。結束後不能再開放，下次上課用新的場次。 */
    public void close() {
        status = SessionStatus.CLOSED;
    }

    /** 學生是否在課程的修課名單上（委派給 CourseRoster.contains）。 */
    public boolean isEligible(String studentId) {
        return roster.contains(studentId);
    }

    /** 查這位學生在本場次是否已有出席紀錄。 */
    public Optional<AttendanceRecord> findCheckIn(String studentId) {
        return records.stream()
                .filter(r -> r.getStudentId().equals(studentId))
                .findFirst();
    }

    /** 裝置回報的定位精度（誤差半徑，越小越準）是否在上限內。 */
    public boolean acceptsLocationAccuracy(double accuracyMeters) {
        return accuracyMeters >= 0 && accuracyMeters <= maxAccuracyMeters;
    }

    /** 裝置回報的位置是否在本場次教室的允許半徑內。 */
    public boolean isWithinAllowedArea(double latitude, double longitude) {
        return distanceToClassroom(latitude, longitude) <= allowedRadiusMeters;
    }

    /** 回報位置與教室之間的地表距離（公尺），Haversine 公式。 */
    public double distanceToClassroom(double latitude, double longitude) {
        double dLat = Math.toRadians(classroomLatitude - latitude);
        double dLon = Math.toRadians(classroomLongitude - longitude);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(latitude)) * Math.cos(Math.toRadians(classroomLatitude))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_METERS * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /**
     * 儲存出席紀錄（UCD Normal Flow 第 8 步）。
     *
     * 寫入時再確認一次場次仍開放（8a），並檢查是否已有紀錄（8b）。
     * 依 D6，點名期間名單不會變，所以這裡不重新檢查資格。
     * 已有紀錄時回傳原始簽到時間，不新增、不覆寫。
     * 簽到時間取到秒：回傳給頁面的時間和之後從資料庫讀出的原始時間才會完全一致。
     */
    public CheckInResult recordCheckIn(Student student, LocalDateTime now) {
        LocalDateTime checkedInAt = now.truncatedTo(ChronoUnit.SECONDS);
        if (!isOpen()) {
            return CheckInResult.of(CheckInStatus.SESSION_UNAVAILABLE);
        }
        Optional<AttendanceRecord> existing = findCheckIn(student.getStudentId());
        if (existing.isPresent()) {
            return CheckInResult.alreadyCheckedIn(existing.get().getCheckedInAt());
        }
        records.add(new AttendanceRecord(this, student, checkedInAt));
        return CheckInResult.saved(checkedInAt);
    }

    public Long getSessionId() { return sessionId; }
    public SessionStatus getStatus() { return status; }
    public CourseRoster getRoster() { return roster; }
    public String getClassroomName() { return classroomName; }
    public double getClassroomLatitude() { return classroomLatitude; }
    public double getClassroomLongitude() { return classroomLongitude; }
    public double getAllowedRadiusMeters() { return allowedRadiusMeters; }
    public double getMaxAccuracyMeters() { return maxAccuracyMeters; }
    public LocalDateTime getOpenedAt() { return openedAt; }
    /** 開放時的應到名單（唯讀）。 */
    public Set<String> getExpectedStudentIds() { return Set.copyOf(expectedStudentIds); }
    /** 唯讀；新增紀錄只能透過 recordCheckIn。 */
    public List<AttendanceRecord> getRecords() { return List.copyOf(records); }
}
