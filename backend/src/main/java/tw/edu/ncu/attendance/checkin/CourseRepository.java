package tw.edu.ncu.attendance.checkin;

import org.springframework.data.jpa.repository.JpaRepository;

/** 課程的資料存取（實作用，不畫進類別圖）。 */
public interface CourseRepository extends JpaRepository<Course, Long> {
}
