package tw.edu.ncu.attendance.checkin;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import jakarta.servlet.http.HttpSession;

import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 「我的課程」頁面的資料（UC-01 的前置條件：卡片要知道目前開放的場次）。
 *
 *   GET /api/student/courses                       我的課程（含已封存）
 *   GET /api/student/courses/{courseId}/history     我在這門課的出席紀錄（View My Attendance History）
 *
 * 每門課回傳目前開放中的場次；沒有開放中的場次時 session 為 null，卡片顯示灰色「簽到」（D2、D3）。
 */
@RestController
public class StudentCourseController {

    private final CourseRosterRepository rosters;
    private final AttendanceSessionRepository sessions;

    public StudentCourseController(CourseRosterRepository rosters, AttendanceSessionRepository sessions) {
        this.rosters = rosters;
        this.sessions = sessions;
    }

    @GetMapping("/api/student/courses")
    @Transactional(readOnly = true)
    public List<CourseCard> myCourses(HttpSession httpSession) {
        Student student = AttendanceSubmissionController.requireStudent(httpSession);
        return rosters.findByMember(student.getStudentId()).stream()
                .map(roster -> {
                    Course course = roster.getCourse();
                    OpenSession open = sessions.findFirstByRosterAndStatus(roster, SessionStatus.OPEN)
                            .map(s -> {
                                LocalDateTime checkedInAt = s.findCheckIn(student.getStudentId())
                                        .map(AttendanceRecord::getCheckedInAt)
                                        .orElse(null);
                                return new OpenSession(s.getSessionId(), s.getClassroomName(), checkedInAt);
                            })
                            .orElse(null);
                    return new CourseCard(course.getCourseId(), course.getName(), course.getTeacherName(),
                            course.getSchedule(), course.getTerm(), course.isArchived(),
                            course.getDefaultClassroomName(), open);
                })
                .toList();
    }

    /**
     * 出席紀錄：只列出開放時我在名單上的場次，新的在前。
     * 已移出課程的學生看不到這門課，也查不到紀錄。
     */
    @GetMapping("/api/student/courses/{courseId}/history")
    @Transactional(readOnly = true)
    public List<HistoryRow> history(@PathVariable Long courseId, HttpSession httpSession) {
        Student student = AttendanceSubmissionController.requireStudent(httpSession);
        String id = student.getStudentId();
        CourseRoster roster = rosters.findByCourseCourseId(courseId)
                .filter(r -> r.contains(id))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到課程"));
        return sessions.findByRosterOrderByOpenedAtAsc(roster).stream()
                .filter(s -> s.getExpectedStudentIds().contains(id) || s.findCheckIn(id).isPresent())
                .sorted(Comparator.comparing(AttendanceSession::getOpenedAt).reversed())
                .map(s -> {
                    LocalDateTime at = s.findCheckIn(id).map(AttendanceRecord::getCheckedInAt).orElse(null);
                    String result = at != null ? "PRESENT" : s.isOpen() ? "OPEN" : "ABSENT";
                    return new HistoryRow(s.getSessionId(), s.getOpenedAt(), s.getClassroomName(), result, at);
                })
                .toList();
    }

    /** 一張課程卡片。session 只有開放中的場次才有值。 */
    public record CourseCard(Long courseId, String courseName, String teacherName, String schedule, String term,
                             boolean archived, String defaultClassroomName, OpenSession session) {
    }

    /** result：PRESENT 已簽到、ABSENT 未簽到、OPEN 點名中尚未簽到。 */
    public record HistoryRow(Long sessionId, LocalDateTime openedAt, String classroomName, String result,
                             LocalDateTime checkedInAt) {
    }

    /** 開放中的場次；checkedInAt 為 null 表示尚未簽到。 */
    public record OpenSession(Long sessionId, String classroomName, LocalDateTime checkedInAt) {
    }
}
