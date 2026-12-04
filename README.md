# SA_attendance_system

系統分析與設計期末專題：課堂點名系統（Classroom Attendance System）。
核心用例為 **Submit Attendance（提交簽到）**。

## 目前內容

| 路徑 | 說明 |
|---|---|
| `web/index.html` | 各頁面的介面原型（學生、教師、登入），上方「頁面預覽」列可切換頁面；按鈕尚未接功能 |
| `web/student-mobile.html` | 學生端手機簽到頁 |
| `web/js/attendance-page.js` | `AttendancePage`：向手機索取定位權限，取得座標與定位精度（後端尚未串接） |

## 本機執行

需要 Python 3：

```bash
python -m http.server 8000 --directory web
```

開啟 <http://localhost:8000>。

> 瀏覽器只允許在 `https://` 或 `localhost` 取得定位。用手機測試時需透過 HTTPS（例如 `cloudflared tunnel --url http://localhost:8000`）。
