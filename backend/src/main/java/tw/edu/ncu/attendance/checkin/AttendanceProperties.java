package tw.edu.ncu.attendance.checkin;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 定位驗證門檻（application.properties 的 attendance.*）。
 * 開放點名時複製到場次上，之後修改設定不影響已開放的場次。
 *
 * @param allowedRadiusMeters 允許簽到半徑，初始測試值 60 公尺
 * @param maxAccuracyMeters   最大允許定位精度數值，初始測試值 50 公尺
 */
@ConfigurationProperties(prefix = "attendance")
public record AttendanceProperties(
        @DefaultValue("60") double allowedRadiusMeters,
        @DefaultValue("50") double maxAccuracyMeters
) {
}
