package tw.edu.ncu.attendance.checkin;

/**
 * 一次簽到嘗試的結果（CheckInResult.status 的型別）。
 *
 * 類別圖不畫這個 enum 的框（D7），值寫在 CheckInResult.status 後面。
 * 括號內是對應的 UCD 流程。「無法取得裝置位置」（5a）由頁面自己判斷，不會出現在這裡。
 */
public enum CheckInStatus {
    /** 場次開放、具資格、尚未簽到：頁面可以開始定位（Normal Flow 2～4）。 */
    READY,
    /** 出席紀錄已儲存（Normal Flow 8～9）。 */
    SAVED,
    /** 已經有出席紀錄，回傳原始簽到時間（4a、8b）。 */
    ALREADY_CHECKED_IN,
    /** 場次不存在、已結束或已被刪除（2a、8a）。 */
    SESSION_UNAVAILABLE,
    /** 學生不在課程的修課名單上（3a）。 */
    INELIGIBLE,
    /** 定位精度超過上限（6a）。 */
    LOW_ACCURACY,
    /** 裝置位置超出教室的允許半徑（7a）。 */
    OUTSIDE_AREA,
    /** 系統無法儲存出席紀錄（8c）。 */
    SAVE_FAILED
}
