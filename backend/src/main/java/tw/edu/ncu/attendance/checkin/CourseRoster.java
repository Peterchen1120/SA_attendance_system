package tw.edu.ncu.attendance.checkin;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.UniqueConstraint;

/**
 * CRC 6：CourseRoster（entity）
 *
 * 一門課的修課名單。
 * - 判斷簽到資格時查這份名單的「目前在名單上」的學生（contains）。
 * - 點名開放期間不能修改名單，教師也不能補登（D6）；檢查由 TeacherCourseController 在修改前進行。
 *   所以「提交當下的名單」就是「開放時的名單」。
 * - 移出學生不刪除資料，只標記移出時間，可以復原（RosterMember）。
 */
@Entity
public class CourseRoster {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long rosterId;

    @OneToOne(optional = false)
    @JoinColumn(name = "course_id", nullable = false, unique = true)
    private Course course;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "course_roster_member", joinColumns = @JoinColumn(name = "roster_id"),
            uniqueConstraints = @UniqueConstraint(
                    name = "uk_roster_member", columnNames = {"roster_id", "student_id"}))
    private List<RosterMember> members = new ArrayList<>();

    protected CourseRoster() {
        // JPA 需要
    }

    public CourseRoster(Course course) {
        this.course = course;
    }

    /** 測試與展示資料用：只有學號、沒有姓名的名單。 */
    public CourseRoster(Course course, Set<String> studentIds) {
        this(course);
        studentIds.forEach(id -> members.add(new RosterMember(id, null)));
    }

    /** 這位學生是否目前在修課名單上。 */
    public boolean contains(String studentId) {
        return studentId != null && find(studentId).map(RosterMember::isActive).orElse(false);
    }

    /** 目前在名單上的學號（開放點名時存成場次的名單快照）。 */
    public Set<String> activeStudentIds() {
        return members.stream().filter(RosterMember::isActive)
                .map(RosterMember::getStudentId).collect(Collectors.toSet());
    }

    public int activeCount() {
        return (int) members.stream().filter(RosterMember::isActive).count();
    }

    public Optional<RosterMember> find(String studentId) {
        return members.stream().filter(m -> m.getStudentId().equals(studentId)).findFirst();
    }

    /**
     * 新增學生。學生之前被移出時改為復原；已在名單上時只更新姓名。
     * @return 這次是否真的讓學生回到（或加入）名單
     */
    public boolean add(String studentId, String name) {
        Optional<RosterMember> existing = find(studentId);
        if (existing.isPresent()) {
            RosterMember m = existing.get();
            m.rename(name);
            if (m.isActive()) {
                return false;
            }
            m.restore();
            return true;
        }
        members.add(new RosterMember(studentId, blankToNull(name)));
        return true;
    }

    /** 移出學生（保留紀錄，可復原）。 */
    public boolean remove(String studentId, LocalDateTime now) {
        Optional<RosterMember> m = find(studentId).filter(RosterMember::isActive);
        m.ifPresent(x -> x.remove(now.truncatedTo(ChronoUnit.SECONDS)));
        return m.isPresent();
    }

    /** 復原被移出的學生。 */
    public boolean restore(String studentId) {
        Optional<RosterMember> m = find(studentId).filter(x -> !x.isActive());
        m.ifPresent(RosterMember::restore);
        return m.isPresent();
    }

    /**
     * 匯入名單。
     * 合併：加入檔案中的學生，原名單中沒出現的學生仍保留。
     * 覆蓋：以檔案為目前名單，未出現的學生會被移出（紀錄保留）。
     */
    public ImportSummary importMembers(Collection<RosterFileParser.Row> rows, boolean replace, LocalDateTime now) {
        Map<String, String> incoming = new LinkedHashMap<>();
        rows.forEach(r -> incoming.put(r.studentId(), r.name()));
        int added = 0;
        int restored = 0;
        int unchanged = 0;
        for (Map.Entry<String, String> e : incoming.entrySet()) {
            Optional<RosterMember> existing = find(e.getKey());
            boolean wasRemoved = existing.isPresent() && !existing.get().isActive();
            if (add(e.getKey(), e.getValue())) {
                if (wasRemoved) restored++; else added++;
            } else {
                unchanged++;
            }
        }
        int removed = 0;
        if (replace) {
            for (RosterMember m : members) {
                if (m.isActive() && !incoming.containsKey(m.getStudentId())) {
                    m.remove(now.truncatedTo(ChronoUnit.SECONDS));
                    removed++;
                }
            }
        }
        return new ImportSummary(added, restored, unchanged, removed);
    }

    public record ImportSummary(int added, int restored, int unchanged, int removed) {
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    public Long getRosterId() { return rosterId; }
    public Course getCourse() { return course; }
    /** 唯讀。 */
    public List<RosterMember> getMembers() { return List.copyOf(members); }
}
