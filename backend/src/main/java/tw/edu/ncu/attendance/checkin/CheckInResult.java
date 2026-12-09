package tw.edu.ncu.attendance.checkin;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * «dataType» 一次簽到嘗試的結果（D1）。只承載回傳值，沒有行為，所以不列 CRC 卡。
 *
 * @param status      結果
 * @param checkedInAt 簽到時間；只有 SAVED、ALREADY_CHECKED_IN 才有值（ALREADY_CHECKED_IN 是原始簽到時間）
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CheckInResult(CheckInStatus status, LocalDateTime checkedInAt) {

    public static CheckInResult of(CheckInStatus status) {
        return new CheckInResult(status, null);
    }

    public static CheckInResult saved(LocalDateTime checkedInAt) {
        return new CheckInResult(CheckInStatus.SAVED, checkedInAt);
    }

    public static CheckInResult alreadyCheckedIn(LocalDateTime originalCheckedInAt) {
        return new CheckInResult(CheckInStatus.ALREADY_CHECKED_IN, originalCheckedInAt);
    }
}
