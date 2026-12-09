package tw.edu.ncu.attendance.checkin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import tw.edu.ncu.attendance.auth.DemoLoginController;

/**
 * 展示資料：資料庫是空的時候，建立一學期份、看起來像真的資料，配合本機展示登入的假帳號。
 * 只在 portal.demo-login-enabled=true 時執行。
 *
 * 陳老師（展示教師）
 *   系統分析與設計  週三 2–4 節  管理二館 I2-301  20 人，已點名 5 次
 *       另外會加入 backend/demo-local-students.csv 裡的學生（不進 git，給組員把自己加進來測試）
 *       黃冠廷 11/20 才加入（前三次顯示「—」）；周家豪 11/26 被移出（紀錄保留）
 *   資料結構        週一 3–4 節  工程五館 E6-A203  5 人，已點名 2 次
 *   資訊管理專題    週五 5–6 節  管理二館 I2-102  3 人，尚未點名
 *   程式設計（二）  114 學年度下學期，已封存
 * 張老師（不能登入，只是讓學生端有別的老師的課）
 *   統計學          週二 3–4 節  志希館 A-205
 *
 * 王小明、林小美是展示學生；李旁聽（113409999）不在任何名單上，用來展示「不具簽到資格」。
 * 目前沒有開放中的場次，由教師端開啟點名。
 */
@Component
@ConditionalOnProperty(name = "portal.demo-login-enabled", havingValue = "true")
public class DemoDataLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataLoader.class);

    // 座標取自 data/ncu-buildings.json（館舍中心點，來源 OpenStreetMap）
    private static final double[] MGMT2 = {24.970725, 121.193612};
    private static final double[] ENG5 = {24.966999, 121.187300};
    private static final double[] ENG2 = {24.967438, 121.191559};
    private static final double[] MGMT1 = {24.970227, 121.193658};

    private static final String TERM = "115 學年度上學期";

    private final CourseRepository courses;
    private final CourseRosterRepository rosters;
    private final AttendanceSessionRepository sessions;
    private final AttendanceProperties thresholds;

    public DemoDataLoader(CourseRepository courses, CourseRosterRepository rosters,
                          AttendanceSessionRepository sessions, AttendanceProperties thresholds) {
        this.courses = courses;
        this.rosters = rosters;
        this.sessions = sessions;
        this.thresholds = thresholds;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (courses.count() > 0) {
            return;
        }
        String chen = DemoLoginController.DEMO_TEACHER.identifier();
        String chenName = DemoLoginController.DEMO_TEACHER.name();
        String ming = DemoLoginController.DEMO_STUDENT.studentId();    // 113403001 王小明
        String mei = DemoLoginController.DEMO_STUDENT_2.studentId();   // 113403002 林小美

        Map<String, String> people = new LinkedHashMap<>();
        people.put(ming, DemoLoginController.DEMO_STUDENT.name());
        people.put(mei, DemoLoginController.DEMO_STUDENT_2.name());
        people.put("113403015", "李佳穎");
        people.put("113403021", "陳柏宇");
        people.put("113403027", "林怡君");
        people.put("113403033", "黃冠廷");
        people.put("013403041", "張書豪");
        people.put("113403048", "吳承恩");
        people.put("113403052", "周家豪");
        people.put("113403060", "劉品妤");
        people.put("113403063", "蔡雅婷");
        people.put("113403069", "許志明");
        people.put("113403074", "楊子萱");
        people.put("113403078", "鄭宇翔");
        people.put("113403082", "謝佩珊");
        people.put("113403085", "郭家銘");
        people.put("113403089", "洪詩涵");
        people.put("113403091", "曾柏翰");
        people.put("113403094", "賴怡安");
        people.put("113403097", "蘇冠宇");

        // ---- 系統分析與設計：名單有變動，點名表會出現「—」與「已移出」 ----
        CourseRoster sa = roster(new Course("系統分析與設計", chen, chenName, "管理二館 I2-301", MGMT2[0], MGMT2[1],
                "週三 2–4 節", TERM), people, List.of(ming, mei, "113403015", "113403021", "113403027",
                "013403041", "113403048", "113403052", "113403060", "113403063", "113403069", "113403074",
                "113403078", "113403082", "113403085", "113403089", "113403091", "113403094", "113403097"));
        localStudents().forEach(r -> sa.add(r.studentId(), r.name()));
        session(sa, "管理二館 I2-301", MGMT2, at(11, 4, 9, 5), Set.of("113403021", "113403085"));
        session(sa, "管理二館 I2-301", MGMT2, at(11, 11, 9, 4), Set.of("113403048", "113403052", "113403094"));
        session(sa, "管理二館 I2-301", MGMT2, at(11, 18, 9, 6), Set.of(ming, "013403041", "113403074"));
        sa.add("113403033", people.get("113403033"));   // 11/20 加選
        session(sa, "管理二館 I2-301", MGMT2, at(11, 25, 9, 3), Set.of(mei, "113403052", "113403085", "113403097"));
        sa.remove("113403052", at(11, 26, 14, 30));       // 11/26 退選
        session(sa, "管理二館 I2-301", MGMT2, at(12, 2, 9, 5), Set.of("113403021", "113403060", "113403069"));

        // ---- 資料結構 ----
        CourseRoster ds = roster(new Course("資料結構", chen, chenName, "工程五館 E6-A203", ENG5[0], ENG5[1],
                "週一 3–4 節", TERM), people, List.of(ming, "113403015", "113403021", "113403048", "113403060"));
        session(ds, "工程五館 E6-A203", ENG5, at(11, 30, 10, 2), Set.of("113403048"));
        session(ds, "工程五館 E6-A203", ENG5, at(12, 7, 10, 4), Set.of());

        // ---- 資訊管理專題：還沒點過名 ----
        roster(new Course("資訊管理專題", chen, chenName, "管理二館 I2-102", MGMT2[0], MGMT2[1],
                "週五 5–6 節", TERM), people, List.of(mei, "113403027", "113403060"));

        // ---- 程式設計（二）：上學期的課，已封存 ----
        CourseRoster prog = roster(new Course("程式設計（二）", chen, chenName, "工程二館 E2-104", ENG2[0], ENG2[1],
                "週四 2–3 節", "114 學年度下學期"), people, List.of(ming, mei, "113403015", "113403027"));
        session(prog, "工程二館 E2-104", ENG2, LocalDateTime.of(2026, 3, 5, 9, 3), Set.of("113403027"));
        session(prog, "工程二館 E2-104", ENG2, LocalDateTime.of(2026, 3, 12, 9, 2), Set.of());
        prog.getCourse().archive(LocalDateTime.of(2026, 7, 1, 12, 0));

        // ---- 統計學：別的老師的課 ----
        CourseRoster stat = roster(new Course("統計學", "demo-teacher-chang", "張老師",
                "志希館（管理學院一館） A-205", MGMT1[0], MGMT1[1], "週二 3–4 節", TERM),
                people, List.of(ming, mei, "113403027", "013403041"));
        session(stat, "志希館（管理學院一館） A-205", MGMT1, at(12, 1, 10, 3), Set.of(mei));
        session(stat, "志希館（管理學院一館） A-205", MGMT1, at(12, 8, 10, 5), Set.of());

        log.info("已建立展示用課程、修課名單與過去的點名紀錄");
    }

    /**
     * 組員自己的學號姓名放在 backend/demo-local-students.csv（欄位：學號,姓名），不進 git：
     * repo 是公開的，不把真實個資寫進程式。檔案不存在或格式不對就略過。
     */
    private static List<RosterFileParser.Row> localStudents() {
        Path file = Path.of("demo-local-students.csv");
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        try {
            List<RosterFileParser.Row> rows = RosterFileParser.parse(file.getFileName().toString(), Files.readAllBytes(file));
            log.info("已從 demo-local-students.csv 加入 {} 位學生到系統分析與設計", rows.size());
            return rows;
        } catch (IOException | RuntimeException e) {
            log.warn("略過 demo-local-students.csv：{}", e.getMessage());
            return List.of();
        }
    }

    private CourseRoster roster(Course course, Map<String, String> people, List<String> ids) {
        CourseRoster roster = new CourseRoster(courses.save(course));
        ids.forEach(id -> roster.add(id, people.get(id)));
        return rosters.save(roster);
    }

    /** 一場已結束的點名：開放時的名單快照裡，除了 absent 以外的人都在開始後幾分鐘內簽到。 */
    private void session(CourseRoster roster, String classroom, double[] where, LocalDateTime openedAt,
                         Set<String> absent) {
        AttendanceSession s = AttendanceSession.open(roster, classroom, where[0], where[1],
                thresholds.allowedRadiusMeters(), thresholds.maxAccuracyMeters(), openedAt);
        s.getExpectedStudentIds().stream().sorted()
                .filter(id -> !absent.contains(id))
                .forEach(id -> s.recordCheckIn(Student.ofId(id),
                        openedAt.plusMinutes(1 + Math.floorMod(id.hashCode(), 11)).plusSeconds(Math.floorMod(id.hashCode(), 53))));
        s.close();
        sessions.save(s);
    }

    private static LocalDateTime at(int month, int day, int hour, int minute) {
        return LocalDateTime.of(2026, month, day, hour, minute);
    }
}
