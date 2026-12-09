package tw.edu.ncu.attendance.checkin;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import tw.edu.ncu.attendance.auth.CurrentUser;

/**
 * 教師端：開放、結束、刪除點名場次（UC-01 以外，讓展示時有場次可以簽到）。
 * 課程與名單的 API 在 TeacherCourseController。
 *
 *   POST   /api/teacher/courses/{courseId}/sessions 開始點名（狀態機圖 open()）
 *   POST   /api/teacher/sessions/{id}/close         結束點名（close()）
 *   DELETE /api/teacher/sessions/{id}               作廢＝刪除場次，出席紀錄一起刪除（delete()，D4）
 *   GET    /api/teacher/sessions/{id}/records        本場次的出席紀錄
 */
@RestController
@RequestMapping("/api/teacher")
public class TeacherSessionController {

    private final CourseRosterRepository rosters;
    private final AttendanceSessionRepository sessions;
    private final AttendanceProperties thresholds;
    private final Clock clock;

    public TeacherSessionController(CourseRosterRepository rosters, AttendanceSessionRepository sessions,
                                    AttendanceProperties thresholds, Clock clock) {
        this.rosters = rosters;
        this.sessions = sessions;
        this.thresholds = thresholds;
        this.clock = clock;
    }

    /** 開始點名。不帶 body 時使用課程的預設教室；帶 body 時改成當次實際教室（D5）。 */
    @PostMapping("/courses/{courseId}/sessions")
    @Transactional
    public ResponseEntity<SessionView> openSession(@PathVariable Long courseId,
                                                   @Valid @RequestBody(required = false) OpenRequest request,
                                                   HttpSession httpSession) {
        CurrentUser teacher = requireTeacher(httpSession);
        // 先鎖名單：和修改名單互斥，「點名期間不能改名單」（D6）才不會被同時進行的修改打破
        CourseRoster roster = rosters.findByCourseIdForUpdate(courseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到課程"));
        Course course = roster.getCourse();
        requireOwner(course, teacher);
        if (course.isArchived()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "課程已封存，不能再開啟點名");
        }
        if (sessions.findFirstByRosterAndStatus(roster, SessionStatus.OPEN).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "這門課已經有開放中的點名");
        }

        String name = course.getDefaultClassroomName();
        Double lat = course.getDefaultClassroomLatitude();
        Double lon = course.getDefaultClassroomLongitude();
        if (request != null && request.classroomName() != null) {
            if (request.latitude() == null || request.longitude() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "更改教室時要同時提供座標");
            }
            name = request.classroomName();
            lat = request.latitude();
            lon = request.longitude();
        }
        if (name == null || lat == null || lon == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "課程沒有預設教室，請指定本次教室");
        }

        AttendanceSession session = sessions.save(AttendanceSession.open(
                roster, name, lat, lon,
                thresholds.allowedRadiusMeters(), thresholds.maxAccuracyMeters(),
                LocalDateTime.now(clock)));
        return ResponseEntity.status(HttpStatus.CREATED).body(SessionView.of(session));
    }

    @PostMapping("/sessions/{sessionId}/close")
    @Transactional
    public SessionView closeSession(@PathVariable Long sessionId, HttpSession httpSession) {
        AttendanceSession session = ownedSessionForUpdate(sessionId, requireTeacher(httpSession));
        session.close();
        return SessionView.of(session);
    }

    @DeleteMapping("/sessions/{sessionId}")
    @Transactional
    public ResponseEntity<Void> deleteSession(@PathVariable Long sessionId, HttpSession httpSession) {
        AttendanceSession session = ownedSessionForUpdate(sessionId, requireTeacher(httpSession));
        sessions.delete(session);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/sessions/{sessionId}/records")
    @Transactional(readOnly = true)
    public List<RecordView> records(@PathVariable Long sessionId, HttpSession httpSession) {
        CurrentUser teacher = requireTeacher(httpSession);
        AttendanceSession session = sessions.findById(sessionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到場次"));
        requireOwner(session.getRoster().getCourse(), teacher);
        return session.getRecords().stream()
                .sorted(Comparator.comparing(AttendanceRecord::getCheckedInAt))
                .map(r -> new RecordView(r.getStudentId(), r.getCheckedInAt()))
                .toList();
    }

    private AttendanceSession ownedSessionForUpdate(Long sessionId, CurrentUser teacher) {
        AttendanceSession session = sessions.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到場次"));
        requireOwner(session.getRoster().getCourse(), teacher);
        return session;
    }

    static CurrentUser requireTeacher(HttpSession httpSession) {
        CurrentUser user = CurrentUser.from(httpSession)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "請先登入"));
        if (!user.isTeacher()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有教師可以操作點名");
        }
        return user;
    }

    static void requireOwner(Course course, CurrentUser teacher) {
        if (!course.isTaughtBy(teacher.identifier())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "不是這門課的授課教師");
        }
    }

    public record OpenRequest(
            String classroomName,
            @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @DecimalMin("-180") @DecimalMax("180") Double longitude) {
    }

    public record SessionView(Long sessionId, SessionStatus status, String classroomName,
                              double allowedRadiusMeters, double maxAccuracyMeters, LocalDateTime openedAt) {
        static SessionView of(AttendanceSession s) {
            return new SessionView(s.getSessionId(), s.getStatus(), s.getClassroomName(),
                    s.getAllowedRadiusMeters(), s.getMaxAccuracyMeters(), s.getOpenedAt());
        }
    }

    public record RecordView(String studentId, LocalDateTime checkedInAt) {
    }
}
