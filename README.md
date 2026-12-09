# SA_attendance_system

系統分析與設計期末專題：課堂點名系統（Classroom Attendance System）。
核心用例為 **Submit Attendance（提交簽到）**。

線上預覽（GitHub Pages）：<https://peterchen1120.github.io/SA_attendance_system/>

## 目前內容

| 路徑 | 說明 |
|---|---|
| `app.html`、`js/app.js` | **連線版**（要搭配後端）：登入、學生我的課程與簽到、教師開啟／結束／作廢點名 |
| `css/app.css` | 原型與連線版共用的樣式 |
| `index.html` | 所有頁面的介面原型，上方「頁面預覽」列可切換：登入、學生（電腦版、手機版簽到）、教師各頁。除了手機版「簽到」外，按鈕尚未接功能 |
| `js/attendance-page.js` | `AttendancePage`：向手機索取定位權限，取得座標與定位精度，並在原課程卡片顯示結果 |
| `js/attendance-session.js` | `AttendanceSession`、`AttendanceSubmissionController` 前端示範版：檢查定位精度（≤ 50 m）與是否在同一棟館舍（距中心 ≤ 60 m）。正式版需移到 Java 後端 |
| `data/ncu-buildings.json` | 中大教學館舍中心點座標（來源 OpenStreetMap，ODbL） |
| `backend/` | Java Spring Boot 後端：NCU Portal 登入與本機展示登入、UC-01 提交簽到 API（`checkin` 套件）、H2 資料庫 |
| `docs/portal-login-guide.md` | Portal 登入串接教學：OAuth 觀念、建議順序、每一步怎麼寫與怎麼驗證 |
| `docs/model-class-log.md` | 設計決策（D1～D8）、CP 版文件待修改清單、程式修改紀錄 |

用手機開啟網址時，預設直接顯示手機版簽到頁。也可以在網址後加 `#mobile`、`#teacher`、`#detail` 等直接開某一頁。

## 本機執行

需要 Python 3，在 repo 根目錄執行：

```bash
python -m http.server 8000
```

開啟 <http://localhost:8000>。

> 瀏覽器只允許在 `https://` 或 `localhost` 取得定位。GitHub Pages 是 HTTPS，可以直接用手機測試定位。

## 後端

需要 Java 17 以上，不用另外安裝 Maven 或資料庫。在 `backend/` 執行：

```powershell
.\mvnw.cmd test             # 跑自動測試
.\mvnw.cmd spring-boot:run  # 啟動，http://localhost:8080
```

啟動後用瀏覽器開 <http://localhost:8080>，就是連線版（`app.html`）；介面原型在 <http://localhost:8080/index.html>。

第一次執行會下載 Maven 與相依套件。資料存在 `backend/data/attendance.mv.db`，要清空就停掉程式、刪掉 `backend/data/`。

### 本機展示登入

`portal.demo-login-enabled=true`（預設）時，空資料庫會建立兩門展示課程，並可用以下網址登入：

| 網址 | 身分 |
|---|---|
| `/auth/demo-login?as=teacher` | 陳老師（兩門課的授課教師） |
| `/auth/demo-login?as=student` | 王小明 113403001（兩門課都在名單上） |
| `/auth/demo-login?as=student2` | 林小美 113403002（只修系統分析與設計） |
| `/auth/demo-login?as=outsider` | 李旁聽 113409999（不在任何名單上） |

### API

| 方法與路徑 | 說明 |
|---|---|
| `GET /auth/me`、`POST /auth/logout` | 目前登入者、登出 |
| `GET /api/student/courses` | 我的課程；每門課附上開放中的場次與是否已簽到 |
| `GET /api/student/courses/{id}/history` | 我在這門課的出席紀錄 |
| `POST /api/sessions/{id}/check-in/start` | 提交簽到第一步：檢查場次、名單、既有紀錄，回 `READY` 才定位 |
| `POST /api/sessions/{id}/check-in` | 提交簽到第二步：body `{"latitude", "longitude", "accuracyMeters"}`，驗證定位並儲存 |
| `GET /api/teacher/courses`、`POST /api/teacher/courses` | 我授課的課程（含封存）、建立課程 |
| `GET /api/teacher/courses/{id}` | 課程詳情：名單與點名表 |
| `POST /api/teacher/courses/{id}/roster/members`、`DELETE …/roster/members/{studentId}`、`POST …/roster/members/{studentId}/restore` | 新增、移出（保留紀錄）、復原學生 |
| `POST /api/teacher/courses/{id}/roster/import?mode=merge\|replace` | 匯入名單（.xlsx 或 .csv，欄位：學號、姓名） |
| `POST /api/teacher/courses/{id}/archive` | 封存課程 |
| `POST /api/teacher/courses/{courseId}/sessions` | 開始點名（不帶 body 用預設教室，或帶 `{"classroomName", "latitude", "longitude"}`） |
| `POST /api/teacher/sessions/{id}/close`、`DELETE /api/teacher/sessions/{id}` | 結束點名、作廢（刪除場次與出席紀錄） |
| `GET /api/teacher/sessions/{id}/records` | 本場次出席紀錄 |

簽到結果一律回 200 與 `{"status": ..., "checkedInAt": ...}`，`status` 為 `READY`、`SAVED`、`ALREADY_CHECKED_IN`、`SESSION_UNAVAILABLE`、`INELIGIBLE`、`LOW_ACCURACY`、`OUTSIDE_AREA`、`SAVE_FAILED` 之一。

> 點名進行中，名單相關的 API 一律回 409（D6）。連線版只做了電腦版頁面；原型裡的手機版簽到頁（`index.html#mobile`）還沒接上這些 API，仍使用瀏覽器內的示範控制器。
