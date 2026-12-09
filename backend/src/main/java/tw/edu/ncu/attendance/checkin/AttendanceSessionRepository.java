package tw.edu.ncu.attendance.checkin;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 場次的資料存取（實作用，不畫進類別圖）。 */
public interface AttendanceSessionRepository extends JpaRepository<AttendanceSession, Long> {

    /**
     * 取出場次並鎖住這一列，直到交易結束。
     * 儲存出席紀錄和教師結束點名都用這個方法，兩者不會交錯：
     * 簽到看到的「場次仍開放」在它寫入紀錄的那一刻一定成立。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from AttendanceSession s where s.sessionId = :id")
    Optional<AttendanceSession> findByIdForUpdate(@Param("id") Long sessionId);

    /** 某份名單目前開放中的場次（同一門課同時最多一個）。 */
    Optional<AttendanceSession> findFirstByRosterAndStatus(CourseRoster roster, SessionStatus status);

    /** 某份名單的所有場次，依開始時間排序（點名表、出席紀錄用）。 */
    List<AttendanceSession> findByRosterOrderByOpenedAtAsc(CourseRoster roster);

    /** 最近一次發起點名的場次（課程排序、「上次點名」用）。 */
    Optional<AttendanceSession> findFirstByRosterOrderByOpenedAtDesc(CourseRoster roster);
}
