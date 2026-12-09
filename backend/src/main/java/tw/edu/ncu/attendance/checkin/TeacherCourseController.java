package tw.edu.ncu.attendance.checkin;

import static tw.edu.ncu.attendance.checkin.TeacherSessionController.requireOwner;
import static tw.edu.ncu.attendance.checkin.TeacherSessionController.requireTeacher;

import java.io.IOException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import tw.edu.ncu.attendance.auth.CurrentUser;

/**
 * 教師端：課程與修課名單（UC-01 以外的功能）。
 *
 *   GET    /api/teacher/courses                                   我授課的課程（含封存）
 *   POST   /api/teacher/courses                                   建立課程
 *   GET    /api/teacher/courses/{id}                              課程詳情：名單與點名表
 *   POST   /api/teacher/courses/{id}/roster/members               新增學生（之前移出的會復原）
 *   DELETE /api/teacher/courses/{id}/roster/members/{studentId}   移出學生（紀錄保留）
 *   POST   /api/teacher/courses/{id}/roster/members/{studentId}/restore  復原學生
 *   POST   /api/teacher/courses/{id}/roster/import?mode=merge|replace    匯入名單（.xlsx／.csv）
 *   POST   /api/teacher/courses/{id}/archive                      封存課程
 *
 * 點名進行中不能修改名單，也沒有補登功能（D6）；封存的課程不能修改名單。違反時回 409。
 */
@RestController
@RequestMapping("/api/teacher/courses")
public class TeacherCourseController {

    private final CourseRepository courses;
    private final CourseRosterRepository rosters;
    private final AttendanceSessionRepository sessions;
    private final Clock clock;

    public TeacherCourseController(CourseRepository courses, CourseRosterRepository rosters,
                                   AttendanceSessionRepository sessions, Clock clock) {
        this.courses = courses;
        this.rosters = rosters;
        this.sessions = sessions;
        this.clock = clock;
    }

    /** 我授課的課程，依最近一次發起點名時間排序（沒點過名的排後面）。 */
    @GetMapping
    @Transactional(readOnly = true)
    public List<TeacherCourse> myCourses(HttpSession httpSession) {
        CurrentUser teacher = requireTeacher(httpSession);
        Comparator<TeacherCourse> byLastOpened = Comparator.comparing(TeacherCourse::lastOpenedAt,
                Comparator.nullsLast(Comparator.reverseOrder()));
        return rosters.findByTeacher(teacher.identifier()).stream()
                .map(this::summary)
                .sorted(byLastOpened.thenComparing(TeacherCourse::courseId))
                .toList();
    }

    @PostMapping
    @Transactional
    public ResponseEntity<TeacherCourse> create(@Valid @RequestBody CreateCourseRequest request, HttpSession httpSession) {
        CurrentUser teacher = requireTeacher(httpSession);
        Course course = courses.save(new Course(
                request.name().strip(), teacher.identifier(), teacher.name(),
                request.classroomName().strip(), request.latitude(), request.longitude(),
                blankToNull(request.schedule()), Course.termOf(LocalDate.now(clock))));
        CourseRoster roster = rosters.save(new CourseRoster(course));
        return ResponseEntity.status(HttpStatus.CREATED).body(summary(roster));
    }

    @GetMapping("/{courseId}")
    @Transactional(readOnly = true)
    public CourseDetail detail(@PathVariable Long courseId, HttpSession httpSession) {
        CurrentUser teacher = requireTeacher(httpSession);
        CourseRoster roster = rosters.findByCourseCourseId(courseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到課程"));
        requireOwner(roster.getCourse(), teacher);
        return detail(roster);
    }

    @PostMapping("/{courseId}/roster/members")
    @Transactional
    public CourseDetail addMember(@PathVariable Long courseId, @Valid @RequestBody AddMemberRequest request,
                                  HttpSession httpSession) {
        CourseRoster roster = editableRoster(courseId, requireTeacher(httpSession));
        String studentId = request.studentId().strip();
        if (!RosterFileParser.STUDENT_ID.matcher(studentId).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "學號格式不正確（英數字 5～20 碼）");
        }
        if (roster.contains(studentId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "這位學生已經在名單上");
        }
        roster.add(studentId, request.name() == null ? null : request.name().strip());
        return detail(roster);
    }

    @DeleteMapping("/{courseId}/roster/members/{studentId}")
    @Transactional
    public CourseDetail removeMember(@PathVariable Long courseId, @PathVariable String studentId,
                                     HttpSession httpSession) {
        CourseRoster roster = editableRoster(courseId, requireTeacher(httpSession));
        if (!roster.remove(studentId, LocalDateTime.now(clock))) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "名單上沒有這位學生");
        }
        return detail(roster);
    }

    @PostMapping("/{courseId}/roster/members/{studentId}/restore")
    @Transactional
    public CourseDetail restoreMember(@PathVariable Long courseId, @PathVariable String studentId,
                                      HttpSession httpSession) {
        CourseRoster roster = editableRoster(courseId, requireTeacher(httpSession));
        if (!roster.restore(studentId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "沒有這位被移出的學生");
        }
        return detail(roster);
    }

    @PostMapping("/{courseId}/roster/import")
    @Transactional
    public ImportResult importRoster(@PathVariable Long courseId, @RequestParam("file") MultipartFile file,
                                     @RequestParam(defaultValue = "merge") String mode, HttpSession httpSession)
            throws IOException {
        CourseRoster roster = editableRoster(courseId, requireTeacher(httpSession));
        if (!mode.equals("merge") && !mode.equals("replace")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "匯入方式只能是合併或覆蓋");
        }
        List<RosterFileParser.Row> rows = RosterFileParser.parse(file.getOriginalFilename(), file.getBytes());
        CourseRoster.ImportSummary summary = roster.importMembers(rows, mode.equals("replace"), LocalDateTime.now(clock));
        return new ImportResult(summary, detail(roster));
    }

    /** 封存課程。點名進行中要先結束點名。 */
    @PostMapping("/{courseId}/archive")
    @Transactional
    public CourseDetail archive(@PathVariable Long courseId, HttpSession httpSession) {
        CourseRoster roster = editableRoster(courseId, requireTeacher(httpSession));
        roster.getCourse().archive(LocalDateTime.now(clock));
        return detail(roster);
    }

    /** 取出可以修改的名單：鎖住名單列，確認是授課教師、課程未封存、目前沒有開放中的點名（D6）。 */
    private CourseRoster editableRoster(Long courseId, CurrentUser teacher) {
        CourseRoster roster = rosters.findByCourseIdForUpdate(courseId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到課程"));
        requireOwner(roster.getCourse(), teacher);
        if (roster.getCourse().isArchived()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "課程已封存，不能再修改");
        }
        if (sessions.findFirstByRosterAndStatus(roster, SessionStatus.OPEN).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "點名進行中，名單暫停修改；請先結束點名");
        }
        return roster;
    }

    private TeacherCourse summary(CourseRoster roster) {
        Course c = roster.getCourse();
        OpenSessionSummary open = sessions.findFirstByRosterAndStatus(roster, SessionStatus.OPEN)
                .map(s -> new OpenSessionSummary(s.getSessionId(), s.getClassroomName(), s.getOpenedAt(),
                        s.getRecords().size(), s.getExpectedStudentIds().size()))
                .orElse(null);
        LocalDateTime lastOpenedAt = sessions.findFirstByRosterOrderByOpenedAtDesc(roster)
                .map(AttendanceSession::getOpenedAt).orElse(null);
        return new TeacherCourse(c.getCourseId(), c.getName(), c.getSchedule(), c.getTerm(), c.isArchived(),
                c.getDefaultClassroomName(), c.getDefaultClassroomLatitude(), c.getDefaultClassroomLongitude(),
                roster.activeCount(), open, lastOpenedAt);
    }

    private CourseDetail detail(CourseRoster roster) {
        List<MemberView> members = roster.getMembers().stream()
                .sorted(Comparator.comparing(RosterMember::getStudentId))
                .map(m -> new MemberView(m.getStudentId(), m.getName(), m.getRemovedAt()))
                .toList();
        List<SessionColumn> columns = sessions.findByRosterOrderByOpenedAtAsc(roster).stream()
                .map(s -> {
                    Map<String, LocalDateTime> checkIns = new LinkedHashMap<>();
                    s.getRecords().forEach(r -> checkIns.put(r.getStudentId(), r.getCheckedInAt()));
                    return new SessionColumn(s.getSessionId(), s.getStatus(), s.getClassroomName(), s.getOpenedAt(),
                            s.getExpectedStudentIds().stream().sorted().toList(), checkIns);
                })
                .toList();
        return new CourseDetail(summary(roster), members, columns);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    public record CreateCourseRequest(
            @NotBlank @Size(max = 60) String name,
            @Size(max = 40) String schedule,
            @NotBlank @Size(max = 60) String classroomName,
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude) {
    }

    public record AddMemberRequest(@NotBlank @Size(max = 20) String studentId, @Size(max = 50) String name) {
    }

    public record TeacherCourse(Long courseId, String courseName, String schedule, String term, boolean archived,
                                String defaultClassroomName, Double defaultClassroomLatitude,
                                Double defaultClassroomLongitude, int memberCount,
                                OpenSessionSummary openSession, LocalDateTime lastOpenedAt) {
    }

    /** 開放中的場次：已簽到人數／應到人數。 */
    public record OpenSessionSummary(Long sessionId, String classroomName, LocalDateTime openedAt,
                                     int checkedInCount, int expectedCount) {
    }

    public record MemberView(String studentId, String name, LocalDateTime removedAt) {
    }

    /** 點名表的一欄（一個場次）。expected：開放時的應到名單；checkIns：學號 → 簽到時間。 */
    public record SessionColumn(Long sessionId, SessionStatus status, String classroomName, LocalDateTime openedAt,
                                List<String> expected, Map<String, LocalDateTime> checkIns) {
    }

    public record CourseDetail(TeacherCourse course, List<MemberView> members, List<SessionColumn> sessions) {
    }

    public record ImportResult(CourseRoster.ImportSummary summary, CourseDetail detail) {
    }
}
