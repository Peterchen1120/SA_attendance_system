# SA_attendance_system

系統分析與設計期末專題：課堂點名系統（Classroom Attendance System）。
核心用例為 **Submit Attendance（提交簽到）**。

線上預覽（GitHub Pages）：<https://peterchen1120.github.io/SA_attendance_system/>

## 目前內容

| 路徑 | 說明 |
|---|---|
| `index.html` | 所有頁面的介面原型，上方「頁面預覽」列可切換：登入、學生（電腦版、手機版簽到）、教師各頁。除了手機版「簽到」外，按鈕尚未接功能 |
| `js/attendance-page.js` | `AttendancePage`：向手機索取定位權限，取得座標與定位精度（後端尚未串接） |

用手機開啟網址時，預設直接顯示手機版簽到頁。也可以在網址後加 `#mobile`、`#teacher`、`#detail` 等直接開某一頁。

## 本機執行

需要 Python 3，在 repo 根目錄執行：

```bash
python -m http.server 8000
```

開啟 <http://localhost:8000>。

> 瀏覽器只允許在 `https://` 或 `localhost` 取得定位。GitHub Pages 是 HTTPS，可以直接用手機測試定位。
