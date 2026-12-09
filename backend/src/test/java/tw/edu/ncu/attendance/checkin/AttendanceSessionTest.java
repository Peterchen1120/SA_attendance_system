package tw.edu.ncu.attendance.checkin;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tw.edu.ncu.attendance.auth.CurrentUser;
import tw.edu.ncu.attendance.auth.UserRole;

/** AttendanceSession 的規則（不需要資料庫）。 */
class AttendanceSessionTest {

    // 管理二館中心點
    static final double LAT = 24.970725;
    static final double LON = 121.193612;
    static final LocalDateTime T1 = LocalDateTime.of(2026, 12, 11, 9, 5);
    static final LocalDateTime T2 = LocalDateTime.of(2026, 12, 11, 9, 7);

    AttendanceSession session;
    Student student;

    @BeforeEach
    void setUp() {
        Course course = new Course("系統分析與設計", "t", "老師", "管理二館", LAT, LON);
        CourseRoster roster = new CourseRoster(course, Set.of("113403001"));
        session = AttendanceSession.open(roster, "管理二館", LAT, LON, 60, 50, T1);
        student = Student.from(new CurrentUser(1L, "s", "學生", "113403001", Set.of(UserRole.STUDENT)));
    }

    @Test
    void newSessionIsOpenAndCloseEndsIt() {
        assertThat(session.isOpen()).isTrue();
        session.close();
        assertThat(session.isOpen()).isFalse();
        assertThat(session.getStatus()).isEqualTo(SessionStatus.CLOSED);
    }

    @Test
    void eligibilityComesFromCourseRoster() {
        assertThat(session.isEligible("113403001")).isTrue();
        assertThat(session.isEligible("113409999")).isFalse();
        assertThat(session.isEligible(null)).isFalse();
    }

    @Test
    void accuracyUpToFiftyMetersIsAccepted() {
        assertThat(session.acceptsLocationAccuracy(50)).isTrue();
        assertThat(session.acceptsLocationAccuracy(50.01)).isFalse();
        assertThat(session.acceptsLocationAccuracy(-1)).isFalse();
    }

    @Test
    void positionWithinSixtyMetersIsInsideAllowedArea() {
        // 緯度每 0.0001 度約 11.1 公尺
        assertThat(session.isWithinAllowedArea(LAT, LON)).isTrue();
        assertThat(session.isWithinAllowedArea(LAT + 0.0005, LON)).isTrue();    // 約 56 公尺
        assertThat(session.isWithinAllowedArea(LAT + 0.0006, LON)).isFalse();   // 約 67 公尺
        assertThat(session.distanceToClassroom(LAT + 0.0005, LON)).isBetween(55.0, 56.5);
    }

    @Test
    void recordCheckInSavesOnce() {
        CheckInResult first = session.recordCheckIn(student, T1);
        assertThat(first).isEqualTo(CheckInResult.saved(T1));

        // 4a／8b：已有紀錄，回傳原始簽到時間，不新增也不覆寫
        CheckInResult second = session.recordCheckIn(student, T2);
        assertThat(second).isEqualTo(CheckInResult.alreadyCheckedIn(T1));
        assertThat(session.getRecords()).hasSize(1);
        assertThat(session.findCheckIn("113403001")).get()
                .extracting(AttendanceRecord::getCheckedInAt).isEqualTo(T1);
    }

    @Test
    void recordCheckInOnClosedSessionIsRejected() {
        session.close();   // 8a：定位期間場次結束
        assertThat(session.recordCheckIn(student, T1).status()).isEqualTo(CheckInStatus.SESSION_UNAVAILABLE);
        assertThat(session.getRecords()).isEmpty();
    }

    @Test
    void studentRequiresStudentRoleAndId() {
        assertThat(Student.from(new CurrentUser(2L, "t", "老師", null, Set.of(UserRole.TEACHER)))).isNull();
        assertThat(Student.from(new CurrentUser(3L, "x", "x", " ", Set.of(UserRole.STUDENT)))).isNull();
        assertThat(student.getStudentId()).isEqualTo("113403001");
    }
}
