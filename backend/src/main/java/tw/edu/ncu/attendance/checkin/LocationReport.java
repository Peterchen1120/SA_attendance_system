package tw.edu.ncu.attendance.checkin;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/**
 * 頁面送來的裝置位置（completeSubmission 的請求內容）。
 * 只是 HTTP 請求的格式，不是領域類別，不畫進類別圖。
 *
 * @param latitude       緯度
 * @param longitude      經度
 * @param accuracyMeters 裝置回報的定位精度（誤差半徑，公尺）
 */
public record LocationReport(
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
        @NotNull @DecimalMin("0") Double accuracyMeters
) {
}
