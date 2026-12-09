package tw.edu.ncu.attendance.checkin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Set;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import tw.edu.ncu.attendance.auth.CurrentUser;

/** 教師端課程與名單：建立課程、編輯／匯入名單、D6（點名期間不能改名單）、封存、學生出席紀錄。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TeacherCourseApiTest {

    static final CurrentUser TEACHER = CheckInApiTest.TEACHER;
    static final CurrentUser STUDENT = CheckInApiTest.STUDENT;

    @Autowired MockMvc mvc;
    @Autowired CourseRepository courses;
    @Autowired CourseRosterRepository rosters;
    @Autowired AttendanceSessionRepository sessions;

    Long courseId;

    @BeforeEach
    void setUp() {
        sessions.deleteAll();
        rosters.deleteAll();
        courses.deleteAll();
        Course course = courses.save(new Course("系統分析與設計", "teacher-a", "陳老師", "管理二館",
                CheckInApiTest.LAT, CheckInApiTest.LON));
        rosters.save(new CourseRoster(course, Set.of("113403001")));
        courseId = course.getCourseId();
    }

    @Test
    void teacherCreatesCourseWithEmptyRoster() throws Exception {
        mvc.perform(post("/api/teacher/courses").session(as(TEACHER)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"軟體工程\",\"schedule\":\"週二 2–4 節\",\"classroomName\":\"工程二館 E2-104\","
                                + "\"latitude\":24.967438,\"longitude\":121.191559}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.courseName").value("軟體工程"))
                .andExpect(jsonPath("$.memberCount").value(0))
                .andExpect(jsonPath("$.term").value(Matchers.containsString("學年度")));
        mvc.perform(get("/api/teacher/courses").session(as(TEACHER)))
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void addRemoveRestoreMember() throws Exception {
        mvc.perform(post(roster("/members")).session(as(TEACHER)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"013403041\",\"name\":\"張書豪\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.course.memberCount").value(2))
                .andExpect(jsonPath("$.members[0].studentId").value("013403041"));

        mvc.perform(delete(roster("/members/113403001")).session(as(TEACHER)))
                .andExpect(jsonPath("$.course.memberCount").value(1))
                .andExpect(jsonPath("$.members[1].removedAt").isNotEmpty());
        // 被移出的學生看不到這門課
        mvc.perform(get("/api/student/courses").session(as(STUDENT))).andExpect(jsonPath("$.length()").value(0));

        mvc.perform(post(roster("/members/113403001/restore")).session(as(TEACHER)))
                .andExpect(jsonPath("$.course.memberCount").value(2));
        mvc.perform(get("/api/student/courses").session(as(STUDENT))).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void invalidOrDuplicateStudentIdRejected() throws Exception {
        mvc.perform(post(roster("/members")).session(as(TEACHER)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"12 3\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("學號")));
        mvc.perform(post(roster("/members")).session(as(TEACHER)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"113403001\"}"))
                .andExpect(status().isConflict());
    }

    /** D6：點名開放期間不能修改名單，也不能封存。 */
    @Test
    void rosterLockedWhileSessionOpen() throws Exception {
        mvc.perform(post("/api/teacher/courses/" + courseId + "/sessions").session(as(TEACHER)))
                .andExpect(status().isCreated());
        mvc.perform(post(roster("/members")).session(as(TEACHER)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentId\":\"113403002\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("點名進行中")));
        mvc.perform(delete(roster("/members/113403001")).session(as(TEACHER))).andExpect(status().isConflict());
        mvc.perform(multipart(roster("/import")).file(csv("學號,姓名\n113403002,林小美\n")).session(as(TEACHER)))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/teacher/courses/" + courseId + "/archive").session(as(TEACHER)))
                .andExpect(status().isConflict());
    }

    @Test
    void importMergeKeepsOthersReplaceRemovesThem() throws Exception {
        mvc.perform(multipart(roster("/import")).file(csv("學號,姓名\n113403002,林小美\n013403041,張書豪\n"))
                        .param("mode", "merge").session(as(TEACHER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.added").value(2))
                .andExpect(jsonPath("$.detail.course.memberCount").value(3))
                .andExpect(jsonPath("$.detail.members[0].studentId").value("013403041"));

        mvc.perform(multipart(roster("/import")).file(csv("113403002,林小美\n"))
                        .param("mode", "replace").session(as(TEACHER)))
                .andExpect(jsonPath("$.summary.unchanged").value(1))
                .andExpect(jsonPath("$.summary.removed").value(2))
                .andExpect(jsonPath("$.detail.course.memberCount").value(1));
    }

    @Test
    void importBig5CsvFromChineseExcel() throws Exception {
        byte[] big5 = "學號,姓名\r\n113403002,林小美\r\n".getBytes(Charset.forName("MS950"));
        mvc.perform(multipart(roster("/import"))
                        .file(new MockMultipartFile("file", "名單.csv", "text/csv", big5)).session(as(TEACHER)))
                .andExpect(jsonPath("$.detail.members[1].name").value("林小美"));
    }

    @Test
    void importRejectsBadFile() throws Exception {
        mvc.perform(multipart(roster("/import")).file(csv("學號,姓名\nabc,錯的\n")).session(as(TEACHER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(Matchers.containsString("第 2 列")));
        mvc.perform(multipart(roster("/import"))
                        .file(new MockMultipartFile("file", "x.pdf", "application/pdf", new byte[] {1}))
                        .session(as(TEACHER)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void archivedCourseCannotOpenOrEdit() throws Exception {
        mvc.perform(post("/api/teacher/courses/" + courseId + "/archive").session(as(TEACHER)))
                .andExpect(jsonPath("$.course.archived").value(true));
        mvc.perform(post("/api/teacher/courses/" + courseId + "/sessions").session(as(TEACHER)))
                .andExpect(status().isConflict());
        mvc.perform(delete(roster("/members/113403001")).session(as(TEACHER))).andExpect(status().isConflict());
        mvc.perform(get("/api/student/courses").session(as(STUDENT)))
                .andExpect(jsonPath("$[0].archived").value(true));
    }

    @Test
    void otherTeacherCannotSeeOrEdit() throws Exception {
        mvc.perform(get("/api/teacher/courses/" + courseId).session(as(CheckInApiTest.OTHER_TEACHER)))
                .andExpect(status().isForbidden());
        mvc.perform(delete(roster("/members/113403001")).session(as(CheckInApiTest.OTHER_TEACHER)))
                .andExpect(status().isForbidden());
    }

    /** 點名表：開放時的名單快照決定「—」；學生的出席紀錄只列應到的場次。 */
    @Test
    void attendanceSheetAndStudentHistory() throws Exception {
        String opened = mvc.perform(post("/api/teacher/courses/" + courseId + "/sessions").session(as(TEACHER)))
                .andReturn().getResponse().getContentAsString();
        String sessionId = opened.replaceAll(".*\"sessionId\":(\\d+).*", "$1");
        mvc.perform(post("/api/teacher/sessions/" + sessionId + "/close").session(as(TEACHER)));
        mvc.perform(post(roster("/members")).session(as(TEACHER)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"studentId\":\"113403002\",\"name\":\"林小美\"}"));

        mvc.perform(get("/api/teacher/courses/" + courseId).session(as(TEACHER)))
                .andExpect(jsonPath("$.sessions.length()").value(1))
                .andExpect(jsonPath("$.sessions[0].expected").value(Matchers.contains("113403001")))
                .andExpect(jsonPath("$.members.length()").value(2));

        mvc.perform(get("/api/student/courses/" + courseId + "/history").session(as(STUDENT)))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].result").value("ABSENT"));
    }

    String roster(String path) {
        return "/api/teacher/courses/" + courseId + "/roster" + path;
    }

    static MockMultipartFile csv(String text) {
        return new MockMultipartFile("file", "roster.csv", "text/csv", text.getBytes(StandardCharsets.UTF_8));
    }

    static MockHttpSession as(CurrentUser user) {
        return CheckInApiTest.as(user);
    }
}
