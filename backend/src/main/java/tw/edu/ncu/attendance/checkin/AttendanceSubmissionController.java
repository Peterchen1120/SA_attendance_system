package tw.edu.ncu.attendance.checkin;

import java.time.Clock;
import java.time.LocalDateTime;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import tw.edu.ncu.attendance.auth.CurrentUser;

/**
 * CRC 5：AttendanceSubmissionController（control）
 *
 * 協調一次簽到嘗試。不在請求之間保存任何學生狀態，所以兩個步驟各自從登入資訊取得學號。
 *
 *   POST /api/sessions/{sessionId}/check-in/start   startSubmission：場次、資格、既有紀錄（UCD 1～4）
 *   POST /api/sessions/{sessionId}/check-in         completeSubmission：定位驗證與儲存（UCD 6～8）
 *
 * 業務結果（READY、SAVED、INELIGIBLE…）一律回 200 加 CheckInResult；
 * 沒登入回 401，登入的不是學生回 403，座標格式錯誤回 400。
 */
@RestController
@RequestMapping("/api/sessions/{sessionId}/check-in")
public class AttendanceSubmissionController {

    private static final Logger log = LoggerFactory.getLogger(AttendanceSubmissionController.class);

    private final AttendanceSessionRepository sessions;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate readTx;
    private final Clock clock;

    public AttendanceSubmissionController(AttendanceSessionRepository sessions,
                                          PlatformTransactionManager txManager,
                                          Clock clock) {
        this.sessions = sessions;
        this.writeTx = new TransactionTemplate(txManager);
        this.readTx = new TransactionTemplate(txManager);
        this.readTx.setReadOnly(true);
        this.clock = clock;
    }

    /**
     * 第一步：學生按下「簽到」。
     * 依序檢查場次是否開放（2a）、是否在修課名單上（3a）、是否已簽到（4a）；都通過才回 READY，頁面收到後才定位。
     */
    @PostMapping("/start")
    public CheckInResult startSubmission(@PathVariable Long sessionId, HttpSession httpSession) {
        Student student = requireStudent(httpSession);
        return readTx.execute(tx -> {
            AttendanceSession session = sessions.findById(sessionId).orElse(null);
            if (session == null || !session.isOpen()) {
                return CheckInResult.of(CheckInStatus.SESSION_UNAVAILABLE);
            }
            if (!session.isEligible(student.getStudentId())) {
                return CheckInResult.of(CheckInStatus.INELIGIBLE);
            }
            return session.findCheckIn(student.getStudentId())
                    .map(r -> CheckInResult.alreadyCheckedIn(r.getCheckedInAt()))
                    .orElse(CheckInResult.of(CheckInStatus.READY));
        });
    }

    /**
     * 第二步：頁面取得位置後送來座標與定位精度。
     * 驗證精度（6a）與距離（7a）後，請場次儲存紀錄；場次在寫入時再確認仍開放（8a）、沒有既有紀錄（8b）。
     */
    @PostMapping
    public CheckInResult completeSubmission(@PathVariable Long sessionId,
                                            @Valid @RequestBody LocationReport location,
                                            HttpSession httpSession) {
        Student student = requireStudent(httpSession);
        try {
            return writeTx.execute(tx -> validateAndRecord(sessionId, student, location));
        } catch (DataIntegrityViolationException e) {
            // 唯一鍵擋下：另一筆同時送出的簽到已先寫入（8b），回傳原始簽到時間
            return existingOrSaveFailed(sessionId, student);
        } catch (DataAccessException | TransactionException e) {
            log.warn("出席紀錄儲存失敗：session={}, {}", sessionId, e.getClass().getSimpleName());
            return CheckInResult.of(CheckInStatus.SAVE_FAILED);   // 8c
        }
    }

    private CheckInResult validateAndRecord(Long sessionId, Student student, LocationReport location) {
        // 鎖住場次這一列：教師結束點名要等這筆簽到寫完，反之亦然
        AttendanceSession session = sessions.findByIdForUpdate(sessionId).orElse(null);
        if (session == null) {
            return CheckInResult.of(CheckInStatus.SESSION_UNAVAILABLE);   // 場次已被刪除
        }
        // 防禦性檢查：本 API 可能被跳過 startSubmission 直接呼叫，所以資格仍要確認
        if (!session.isEligible(student.getStudentId())) {
            return CheckInResult.of(CheckInStatus.INELIGIBLE);
        }
        if (!session.acceptsLocationAccuracy(location.accuracyMeters())) {
            return CheckInResult.of(CheckInStatus.LOW_ACCURACY);
        }
        if (!session.isWithinAllowedArea(location.latitude(), location.longitude())) {
            return CheckInResult.of(CheckInStatus.OUTSIDE_AREA);
        }
        CheckInResult result = session.recordCheckIn(student, LocalDateTime.now(clock));
        if (result.status() == CheckInStatus.SAVED) {
            sessions.flush();   // 在這裡就寫進資料庫，唯一鍵衝突才會在 try 區塊內被接到
        }
        return result;
    }

    private CheckInResult existingOrSaveFailed(Long sessionId, Student student) {
        try {
            return readTx.execute(tx -> sessions.findById(sessionId)
                    .flatMap(s -> s.findCheckIn(student.getStudentId()))
                    .map(r -> CheckInResult.alreadyCheckedIn(r.getCheckedInAt()))
                    .orElse(CheckInResult.of(CheckInStatus.SAVE_FAILED)));
        } catch (DataAccessException | TransactionException e) {
            return CheckInResult.of(CheckInStatus.SAVE_FAILED);
        }
    }

    /** CRC 1：從登入資訊取得 Student。 */
    static Student requireStudent(HttpSession httpSession) {
        CurrentUser user = CurrentUser.from(httpSession)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "請先登入"));
        Student student = Student.from(user);
        if (student == null) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有學生可以簽到");
        }
        return student;
    }
}
