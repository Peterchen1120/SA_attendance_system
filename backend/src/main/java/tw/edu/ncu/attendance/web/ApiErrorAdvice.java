package tw.edu.ncu.attendance.web;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;

import tw.edu.ncu.attendance.checkin.RosterFileParser.InvalidRosterFileException;

/**
 * API 錯誤回應統一成 {"message": "..."}，前端可以直接顯示。
 * 只處理我們自己丟出、訊息是給使用者看的例外；其他例外照 Spring 預設處理，不把內部訊息送給瀏覽器。
 */
@RestControllerAdvice
public class ApiErrorAdvice {

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> status(ResponseStatusException e) {
        String reason = e.getReason() == null ? "" : e.getReason();
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", reason));
    }

    @ExceptionHandler(InvalidRosterFileException.class)
    public ResponseEntity<Map<String, String>> rosterFile(InvalidRosterFileException e) {
        return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> tooLarge() {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of("message", "檔案太大（上限 5 MB）。"));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> invalid() {
        return ResponseEntity.badRequest().body(Map.of("message", "資料格式不正確，請檢查必填欄位。"));
    }
}
