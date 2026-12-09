package tw.edu.ncu.attendance.checkin;

/**
 * 點名場次的狀態（對應狀態機圖，D2）。
 *
 * 場次在教師開始點名時才建立，所以沒有「準備中」；作廢就是刪除場次，所以也沒有「已作廢」。
 * 課程沒有 OPEN 的場次時，即視為點名未開放。
 *
 * 類別圖不畫這個 enum 的框（D7），值寫在屬性後面：status: SessionStatus {OPEN, CLOSED}
 */
public enum SessionStatus {
    OPEN,
    CLOSED
}
