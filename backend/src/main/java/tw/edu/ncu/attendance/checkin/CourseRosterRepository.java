package tw.edu.ncu.attendance.checkin;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 修課名單的資料存取（實作用，不畫進類別圖）。 */
public interface CourseRosterRepository extends JpaRepository<CourseRoster, Long> {

    /** 學號目前在哪些課程的名單上（「我的課程」用；已移出的不算）。 */
    @Query("select r from CourseRoster r join r.members m"
            + " where m.studentId = :studentId and m.removedAt is null order by r.course.courseId")
    List<CourseRoster> findByMember(@Param("studentId") String studentId);

    /** 某位教師授課的課程名單。 */
    @Query("select r from CourseRoster r where r.course.teacherIdentifier = :identifier order by r.course.courseId")
    List<CourseRoster> findByTeacher(@Param("identifier") String teacherIdentifier);

    Optional<CourseRoster> findByCourseCourseId(Long courseId);

    /**
     * 取出名單並鎖住這一列，直到交易結束。
     * 開啟點名與修改名單都先取這把鎖，「點名期間不能改名單」（D6）的檢查不會和開啟點名交錯。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from CourseRoster r where r.course.courseId = :courseId")
    Optional<CourseRoster> findByCourseIdForUpdate(@Param("courseId") Long courseId);
}
