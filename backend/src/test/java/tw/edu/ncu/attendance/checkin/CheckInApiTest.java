package tw.edu.ncu.attendance.checkin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import jakarta.persistence.EntityManager;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import tw.edu.ncu.attendance.auth.CurrentUser;
import tw.edu.ncu.attendance.auth.UserRole;

/**
 * UC-01 提交簽到：從 HTTP API 到資料庫的整合測試。
 * 測試名稱對應 UCD 的 Normal Flow 與 2a～8c。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CheckInApiTest {

    // 管理二館中心點
    static final double LAT = 24.970725;
    static final double LON = 121.193612;

    static final CurrentUser TEACHER = new CurrentUser(-2L, "teacher-a", "陳老師", null, Set.of(UserRole.TEACHER));
    static final CurrentUser OTHER_TEACHER = new CurrentUser(-5L, "teacher-b", "林老師", null, Set.of(UserRole.TEACHER));
    static final CurrentUser STUDENT = new CurrentUser(-1L, "s1", "王小明", "113403001", Set.of(UserRole.STUDENT));
    static final CurrentUser OUTSIDER = new CurrentUser(-4L, "s9", "李旁聽", "113409999", Set.of(UserRole.STUDENT));

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired CourseRepository courses;
    @Autowired CourseRosterRepository rosters;
    @Autowired AttendanceSessionRepository sessions;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

    Long courseId;

    @BeforeEach
    void setUp() {
        sessions.deleteAll();
        rosters.deleteAll();
        courses.deleteAll();
        Course course = courses.save(new Course("系統分析與設計", "teacher-a", "陳老師", "管理二館", LAT, LON));
        rosters.save(new CourseRoster(course, Set.of("113403001")));
        courseId = course.getCourseId();
    }

    // ---------- 權限 ----------

    @Test
    void notLoggedInGets401() throws Exception {
        mvc.perform(post("/api/sessions/1/check-in/start")).andExpect(status().isUnauthorized());
    }

    @Test
    void teacherCannotCheckIn() throws Exception {
        mvc.perform(post("/api/sessions/1/check-in/start").session(as(TEACHER))).andExpect(status().isForbidden());
    }

    @Test
    void invalidCoordinatesGet400() throws Exception {
        long id = openSession();
        mvc.perform(post("/api/sessions/" + id + "/check-in").session(as(STUDENT))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":999,\"longitude\":121,\"accuracyMeters\":10}"))
                .andExpect(status().isBadRequest());
    }

    // ---------- Normal Flow ----------

    @Test
    void normalFlowSavesOneRecordAndShowsCheckedIn() throws Exception {
        long id = openSession();

        assertThat(start(id, STUDENT).get("status").asText()).isEqualTo("READY");

        JsonNode saved = complete(id, STUDENT, LAT, LON, 20);
        assertThat(saved.get("status").asText()).isEqualTo("SAVED");
        assertThat(saved.get("checkedInAt").asText()).isNotBlank();

        // 卡片：開放中且已簽到
        mvc.perform(get("/api/student/courses").session(as(STUDENT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].session.sessionId").value(id))
                .andExpect(jsonPath("$[0].session.checkedInAt").value(saved.get("checkedInAt").asText()));
        assertThat(recordCount(id)).isEqualTo(1);
    }

    // ---------- 2a、3a、4a ----------

    @Test
    void a2_sessionThatDoesNotExistIsUnavailable() throws Exception {
        assertThat(start(999_999L, STUDENT).get("status").asText()).isEqualTo("SESSION_UNAVAILABLE");
    }

    @Test
    void a2_closedSessionIsUnavailable() throws Exception {
        long id = openSession();
        closeSession(id);
        assertThat(start(id, STUDENT).get("status").asText()).isEqualTo("SESSION_UNAVAILABLE");
    }

    @Test
    void a3_studentNotOnRosterIsIneligible() throws Exception {
        long id = openSession();
        assertThat(start(id, OUTSIDER).get("status").asText()).isEqualTo("INELIGIBLE");
        // 跳過 start 直接送座標也擋得住
        assertThat(complete(id, OUTSIDER, LAT, LON, 10).get("status").asText()).isEqualTo("INELIGIBLE");
        assertThat(recordCount(id)).isZero();
    }

    @Test
    void a4_alreadyCheckedInReturnsOriginalTime() throws Exception {
        long id = openSession();
        String original = complete(id, STUDENT, LAT, LON, 10).get("checkedInAt").asText();

        JsonNode again = start(id, STUDENT);
        assertThat(again.get("status").asText()).isEqualTo("ALREADY_CHECKED_IN");
        assertThat(again.get("checkedInAt").asText()).isEqualTo(original);
    }

    // ---------- 6a、7a ----------

    @Test
    void a6_lowAccuracyIsRejected() throws Exception {
        long id = openSession();
        assertThat(complete(id, STUDENT, LAT, LON, 50.5).get("status").asText()).isEqualTo("LOW_ACCURACY");
        assertThat(complete(id, STUDENT, LAT, LON, 50).get("status").asText()).isEqualTo("SAVED");
    }

    @Test
    void a7_outsideAllowedAreaIsRejected() throws Exception {
        long id = openSession();
        assertThat(complete(id, STUDENT, LAT + 0.0006, LON, 10).get("status").asText()).isEqualTo("OUTSIDE_AREA");
        assertThat(recordCount(id)).isZero();
    }

    // ---------- 8a、8b ----------

    @Test
    void a8a_sessionClosedWhileLocatingIsNotSaved() throws Exception {
        long id = openSession();
        assertThat(start(id, STUDENT).get("status").asText()).isEqualTo("READY");
        closeSession(id);   // 學生定位期間，教師結束點名
        assertThat(complete(id, STUDENT, LAT, LON, 10).get("status").asText()).isEqualTo("SESSION_UNAVAILABLE");
        assertThat(recordCount(id)).isZero();
    }

    @Test
    void a8a_sessionDeletedWhileLocatingIsNotSaved() throws Exception {
        long id = openSession();
        mvc.perform(delete("/api/teacher/sessions/" + id).session(as(TEACHER))).andExpect(status().isNoContent());
        assertThat(complete(id, STUDENT, LAT, LON, 10).get("status").asText()).isEqualTo("SESSION_UNAVAILABLE");
    }

    @Test
    void a8b_simultaneousSubmissionsKeepExactlyOneRecord() throws Exception {
        long id = openSession();
        int n = 8;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<JsonNode>> futures = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Callable<JsonNode> task = () -> {
                go.await();
                return complete(id, STUDENT, LAT, LON, 10);
            };
            futures.add(pool.submit(task));
        }
        go.countDown();

        List<JsonNode> results = new ArrayList<>();
        for (Future<JsonNode> f : futures) {
            results.add(f.get());
        }
        pool.shutdown();

        assertThat(results).filteredOn(r -> r.get("status").asText().equals("SAVED")).hasSize(1);
        assertThat(results).filteredOn(r -> r.get("status").asText().equals("ALREADY_CHECKED_IN")).hasSize(n - 1);
        // 每一筆回傳的都是同一個原始簽到時間
        assertThat(results).extracting(r -> r.get("checkedInAt").asText()).containsOnly(results.get(0).get("checkedInAt").asText());
        assertThat(recordCount(id)).isEqualTo(1);
    }

    // ---------- 教師端（展示用） ----------

    @Test
    void deletingSessionAlsoDeletesItsRecords() throws Exception {
        long id = openSession();
        complete(id, STUDENT, LAT, LON, 10);
        mvc.perform(delete("/api/teacher/sessions/" + id).session(as(TEACHER))).andExpect(status().isNoContent());
        assertThat(sessions.findById(id)).isEmpty();
        Long remaining = tx.execute(s -> em.createQuery("select count(r) from AttendanceRecord r", Long.class)
                .getSingleResult());
        assertThat(remaining).isZero();
    }

    @Test
    void onlyOneOpenSessionPerCourseAndOnlyItsTeacher() throws Exception {
        openSession();
        mvc.perform(post("/api/teacher/courses/" + courseId + "/sessions").session(as(TEACHER)))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/teacher/courses/" + courseId + "/sessions").session(as(OTHER_TEACHER)))
                .andExpect(status().isForbidden());
    }

    @Test
    void myCoursesShowsNoSessionWhenNotOpen() throws Exception {
        mvc.perform(get("/api/student/courses").session(as(STUDENT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].courseName").value("系統分析與設計"))
                .andExpect(jsonPath("$[0].session").doesNotExist());
        mvc.perform(get("/api/student/courses").session(as(OUTSIDER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    // ---------- helpers ----------

    static MockHttpSession as(CurrentUser user) {
        MockHttpSession s = new MockHttpSession();
        s.setAttribute(CurrentUser.SESSION_KEY, user);
        return s;
    }

    long openSession() throws Exception {
        String body = mvc.perform(post("/api/teacher/courses/" + courseId + "/sessions").session(as(TEACHER)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("sessionId").asLong();
    }

    void closeSession(long id) throws Exception {
        mvc.perform(post("/api/teacher/sessions/" + id + "/close").session(as(TEACHER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"));
    }

    JsonNode start(long id, CurrentUser user) throws Exception {
        String body = mvc.perform(post("/api/sessions/" + id + "/check-in/start").session(as(user)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    JsonNode complete(long id, CurrentUser user, double lat, double lon, double accuracy) throws Exception {
        String content = json.writeValueAsString(new LocationReport(lat, lon, accuracy));
        String body = mvc.perform(post("/api/sessions/" + id + "/check-in").session(as(user))
                        .contentType(MediaType.APPLICATION_JSON).content(content))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    int recordCount(long id) {
        Integer n = tx.execute(s -> sessions.findById(id).map(x -> x.getRecords().size()).orElse(0));
        return n == null ? 0 : n;
    }
}
