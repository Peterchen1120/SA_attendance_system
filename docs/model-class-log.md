# 設計決策與待修改清單

這份文件記錄開發前討論出來的決定，以及這些決定讓 CP 版文件（`大樓住戶包裹管理系統 CP.docx`）、類別圖（CD）、CRC 和程式各有哪些地方要改。改完一項就在前面打勾。

---

## 一、決策紀錄

| # | 日期 | 決定 | 理由 |
|---|---|---|---|
| D1 | 2026-12-09 | `CheckInResult` 畫成 `«dataType»`，不做 CRC。其他潛在 class（Course、LocationReading 等）先不納入 | 它只承載回傳值，沒有責任和協作者 |
| D2 | 2026-12-09 | 場次狀態只有 `OPEN`、`CLOSED`。不設 Prepared（教師開始點名時才建立場次），也不設 Voided（作廢＝刪除場次） | 「未開放」等於「這門課目前沒有 OPEN 的場次」，不需要用物件來表示 |
| D3 | 2026-12-09 | 簽到按鈕只有三種狀態，刪掉「場次已結束」這一種 | 學生端不需要區分「還沒開始」和「已經結束」，兩者都是灰色、不能按 |
| D4 | 2026-12-09 | 出席紀錄依附場次（組員共識）：刪除場次時，紀錄一起刪除 | 作廢的是誤開的場次，裡面的紀錄沒有保留的意義 |
| D5 | 2026-12-09 | 用詞統一為 **Classroom／教室**，不再使用 venue、上課地點。教室的名稱和座標存在 `AttendanceSession` 上，不另外建立 Classroom class | 見下方說明 |
| D6 | 2026-12-09 | **點名開放期間，不開放任何更動修課名單的功能**（編輯模式新增／移出學生、Excel 匯入合併／覆蓋都停用），**也不提供教師補登出席** | 名單在整場點名中不會變，所以資格只要在提交時檢查一次，儲存時不必再查，UCD 的 8d 可以整條刪除。代價是中途加選的學生，當堂沒有出席紀錄 |
| D7 | 2026-12-09 | SessionStatus、CheckInStatus 在程式裡維持 enum；類別圖**不畫 enum 的框**，CRC 也不做。值用大括號寫在屬性後面，例如 `status: SessionStatus {OPEN, CLOSED}` | 類別圖保持精簡。屬性後面列出值，型別名稱才不會在圖上懸空沒有定義 |
| D8 | 2026-12-09 | 資料庫用 H2 檔案模式；建置用 Maven Wrapper；登入程式的 TODO 步驟 2～9 全部完成 | H2 內嵌在程式裡，組員不用另外安裝資料庫；Maven Wrapper 讓組員不用另外裝 Maven |

### D6：補充說明

- 系統只有一份名單：課程的**修課名單**（CourseRoster）。判斷資格時直接查課程的修課名單。
- 2026-12-09 補充：為了點名表的「—（當次不在名單）」，場次開放時會另外記一份**應到學號快照**（`AttendanceSession.expectedStudentIds`）。它只用來顯示歷史點名表，**不參與資格判斷**；因為點名期間名單鎖住，快照和名單在點名期間一定相同。見第二節「程式和現有 CRC 的差異」。
- 名單在點名期間被鎖住，所以「看提交當下的名單」和「看開放那一刻的名單」結果一定相同。文件一律寫「修課名單」，不要再寫 session roster、場次的有效修課名單、當下有效的修課名單。
- 場次是否開放，在儲存時仍然要再查一次（8a），因為學生定位的那幾秒內，教師還是可能結束點名。
- 這兩條規則屬於教師端（不在 UC-01 範圍），但要寫進概述，讓讀者知道 UC-01 為什麼不需要在儲存時重新檢查資格。

### D5：為什麼教室座標放在場次上，而不是另外建 Classroom class

1. **每一場的教室可能不同**：概述寫「教師開放點名時，系統帶入預設教室，並允許教師依實際上課地點調整當次教室」。簽到驗證要看的是「這一場」的教室，不是課程的預設教室。
2. **已經發生的場次，驗證依據不會跑掉**：開放點名時，把教室名稱和座標複製到場次上。之後就算教師修改課程的預設教室，舊場次的紀錄和判斷依據也不會變。
3. **UC-01 只需要座標**：簽到只用座標算距離，教室本身沒有行為。依 D1，不另外建立 class。
4. **座標的實際意義**：教室座標取的是所在館舍的中心點（`data/ncu-buildings.json`，來源 OpenStreetMap），不是教室本身的位置。允許半徑 60 公尺，就是用來判斷學生是不是在同一棟館舍裡。

可以直接放進類別圖說明的文字：

> AttendanceSession 的 classroomName、classroomLatitude、classroomLongitude 在教師開放點名時，由課程預設教室帶入，教師可以改成當次的實際教室。存在場次上，是因為每場的教室可能不同，而且已發生場次的驗證依據不應隨課程設定改變。

---

## 二、類別圖與 CRC 的型別和關係

### 型別一覽

| 型別 | 程式 | 類別圖 | CRC | 用在哪裡 | 屬性／值 |
|---|---|---|---|---|---|
| `CheckInResult` | Java record | 畫一個 `«dataType»` 框（D1） | 不做 | `AttendanceSession.recordCheckIn()`、`AttendanceSubmissionController.startSubmission()`、`completeSubmission()` 的回傳值 | `status: CheckInStatus`、`checkedInAt: LocalDateTime [0..1]`（只有 `SAVED`、`ALREADY_CHECKED_IN` 才有值） |
| `CheckInStatus` | Java enum | **不畫框**，值寫在屬性後面（D7） | 不做 | `CheckInResult.status` 的型別 | `READY`、`SAVED`、`ALREADY_CHECKED_IN`、`SESSION_UNAVAILABLE`、`INELIGIBLE`、`LOW_ACCURACY`、`OUTSIDE_AREA`、`SAVE_FAILED` |
| `SessionStatus` | Java enum（前端已有） | **不畫框**，值寫在屬性後面（D7） | 不做 | `AttendanceSession.status` 的型別 | `OPEN`、`CLOSED` |

### 類別圖上 enum 屬性的寫法（D7）

不畫 enum 的框，但屬性型別後面要用大括號把值列出來，讓讀者知道這個型別有哪些值：

```
AttendanceSession
  status: SessionStatus {OPEN, CLOSED}

«dataType» CheckInResult
  status: CheckInStatus {READY, SAVED, ALREADY_CHECKED_IN,
                         SESSION_UNAVAILABLE, INELIGIBLE,
                         LOW_ACCURACY, OUTSIDE_AREA, SAVE_FAILED}
  checkedInAt: LocalDateTime [0..1]
```

CRC 2 背面的屬性也照這個寫法：`status: SessionStatus {OPEN, CLOSED}`。

圖說（不做 CRC、不畫 enum 框的說明）：

> CheckInResult 是資料型別，只負責承載回傳值，沒有自己的責任和協作者，所以不另外列 CRC 卡。SessionStatus、CheckInStatus 是列舉型別，可用的值直接寫在屬性後的大括號內，不另外畫框，也不列 CRC 卡。

如果老師要求 CD 和 CRC 一一對應，就補一張精簡的 CheckInResult 卡：Type 寫 data type，Responsibility 寫「承載簽到結果狀態與原始簽到時間」，Collaborators 寫 AttendanceSession、AttendanceSubmissionController。

### 關係

- **AttendanceSession ◆── AttendanceRecord（組合，D4）**：菱形畫在 AttendanceSession 那一端，多重性是 1 ◆── 0..*。

### 開發時新增的類別

開發 UC-01 時，程式多了下面這些類別。只有 **Course** 需要你們決定要不要畫進類別圖，其他都是實作用的類別，不畫。

| 類別 | 用途 | 要畫在 CD／CRC 嗎 |
|---|---|---|
| **`Course`**（entity） | 課程：課名、授課教師、預設教室。「我的課程」卡片要顯示課名和教師，開放點名時要帶入預設教室，所以實作上需要。CourseRoster 透過它知道自己屬於哪門課（CourseRoster 1 ── 1 Course） | **待決定**。UC-01 的流程用不到它，所以可以不畫；如果畫，CD 加一個框，關聯 CourseRoster 1 ── 1 Course，CRC 要補一張卡 |
| `StudentCourseController` | `GET /api/student/courses`：「我的課程」卡片的資料，告訴頁面每門課目前開放的場次 | 不畫。屬於 UC-01 的前置條件，不是 UC-01 本身 |
| `TeacherSessionController` | 教師開放、結束、刪除場次（狀態機圖的 open()、close()、delete()），讓展示時有場次可以簽 | 不畫。屬於教師端用例 |
| `AttendanceSessionRepository`、`CourseRosterRepository`、`CourseRepository` | 存取資料庫 | 不畫。資料存取的實作細節 |
| `LocationReport` | `completeSubmission` 收到的請求內容（緯度、經度、定位精度） | 不畫。HTTP 請求格式，不是領域類別（D1 已決定 LocationReading 不納入） |
| `AttendanceProperties`、`ClockConfig`、`DemoDataLoader` | 定位門檻設定、伺服器時間、展示資料 | 不畫 |
| `FrontendConfig` | 由後端提供前端檔案（`/` → `index.html`），前端和 API 同一個網址 | 不畫 |
| **`RosterMember`**（embeddable，CourseRoster 的一部分） | 名單上的一位學生：`studentId`、`name`、`removedAt`（移出時間，null 表示在名單上）。移出不刪資料，可以復原 | **要決定**。它是 CourseRoster 的組成部分，不是獨立類別：建議不另外畫框，把 CourseRoster 的屬性寫成 `members: RosterMember [0..*]`，或在圖說寫「名單成員含學號、姓名、移出時間」。不需要 CRC |
| `TeacherCourseController` | 教師端課程與名單：建立課程、課程詳情（點名表）、新增／移出／復原學生、匯入名單、封存課程。修改名單前檢查沒有 OPEN 場次（D6） | 不畫。屬於教師端用例 |
| `RosterFileParser` | 讀取上傳的名單檔（.xlsx／.csv，Big5 或 UTF-8） | 不畫。檔案格式處理 |
| `ApiErrorAdvice` | API 錯誤統一回 `{"message": ...}`，前端直接顯示 | 不畫 |

CRC 4 **AttendancePage**（boundary）對應的是 `index.html` 的學生「我的課程」頁（`js/app.js` 裡的 `submitCheckIn`、`requestDeviceLocation`、`showCheckInResult`）。手機版原型頁已移除。

### 程式和現有 CRC 的差異

寫程式時發現下面幾個地方和 CP 版 CRC 不完全一樣。請決定要改文件還是維持現狀：

- [ ] **CRC 1 Student**：程式裡的 Student 不存資料表，由登入資訊（`CurrentUser`）產生，出席紀錄用 `studentId` 欄位關聯學生。CD 上的 Student ── AttendanceRecord 關聯不用改；如果想寫清楚，可以在 CRC 1 背面加一句「學號來自 Portal 登入資訊」。
- [ ] **CRC 2 AttendanceSession**：
  - 屬性多了 `openedAt: LocalDateTime`（開放時間）和 `classroomName: String`（D5 已列為選擇性）。
  - 多了一個操作 `distanceToClassroom(latitude, longitude): double`，算回報位置到教室的距離，`isWithinAllowedArea` 會用到。可以在 CD 上畫成私有操作 `- distanceToClassroom()`，或不畫。
  - `recordCheckIn` 的參數是 `(student: Student, checkedInAt: LocalDateTime)`，簽到時間取到秒。
- [ ] **CRC 5 AttendanceSubmissionController**：`completeSubmission` 一開始也會檢查 `isEligible`。D6 之後，儲存時不需要「因為名單可能改變」而重新檢查；這裡的檢查是因為 API 可能被跳過 `startSubmission` 直接呼叫，屬於防禦性檢查。可以在 CRC 5 加一句「completeSubmission 也確認資格，防止跳過第一步直接送出」，或不寫進文件。
- [ ] **CRC 6 CourseRoster**：多了和 Course 的關聯（見上表），要看 Course 畫不畫。成員從「學號清單」變成 `RosterMember`（學號、姓名、移出時間），`contains()` 只算目前在名單上的學生。CRC 6 的責任可以補一句「移出學生時保留紀錄，可復原」（教師端功能，不影響 UC-01）。
- [ ] **CRC 2 AttendanceSession（2026-12-09 新增）**：多了屬性 `expectedStudentIds: String [0..*]`，開放時從名單複製，只給點名表顯示「當次不在名單」用。`isEligible` 仍然查 CourseRoster（D6 不變）。CD 可以不畫這個屬性；如果畫，圖說要寫明它不參與資格判斷。
- [ ] **Course（如果決定要畫）**：多了 `schedule`（上課時間，只顯示用）、`term`（學期）、`archivedAt`（封存時間）。封存後不能開啟點名、不能改名單。

---

## 三、CP 版文件修改清單

### 封面與前言

- [ ] **AI 使用聲明**：「正式 UML 須由組員依課程規定自行建立」、「本次修訂未驗證 Java 實作」這兩句讀起來像內部備註，要依實際情況改寫。
- [ ] **範本殘留**：文件後半段的 GitHub 連結、影片、畫面截圖，以及 `Concierge.java`、`Parcel.java`、`PickupRecord.java`、`Resident.java`，都還是大樓包裹系統的內容，要換成本專題的。
- [ ] **檔名**：「大樓住戶包裹管理系統 CP.docx」要改名。

### 概述

- [ ] 第 3 段（教師可在課程詳情頁…）加上兩條規則（D6）：
  > 點名開放期間，系統不開放修課名單的新增、移出與匯入；教師須於點名結束後才能更新名單。系統不提供教師補登出席紀錄。

### 詞彙表

- [ ] 保留 `Classroom｜教室`（D5）。全文的 venue、上課地點、指定地點，都統一用這個詞。

### REQ1、REQ1-1（敘述性細部描述）

- [ ] REQ1 第 2 段：「位於當次場次指定上課地點的允許範圍內」改成「位於當次場次指定教室的允許範圍內」（D5）。
- [ ] REQ1、REQ1-1 提到「場次尚未開放或已結束」的地方，改成「目前沒有開放中的場次」（D2）。
- [ ] REQ1 第 1 段：「依登入學號核對當次場次的有效修課名單」改成「依登入學號核對課程的修課名單」（D6）。
- [ ] REQ1 第 3 段：「系統於儲存時依序再次確認場次仍為開放狀態、學生仍在有效修課名單中，以及該學生是否已有本場次的出席紀錄」刪掉「學生仍在有效修課名單中」；後面「若場次仍為開放狀態、學生仍具有簽到資格且尚無既有出席紀錄」刪掉「學生仍具有簽到資格」（D6）。
- [ ] REQ1-1 第 1 段：「學生不在當次場次的有效修課名單中」改成「學生不在課程的修課名單中」（D6）。
- [ ] REQ1-1 第 3 段：「發現場次已不再開放、學生已被移出有效修課名單，或系統無法完成儲存」刪掉「學生已被移出有效修課名單」（D6）。
- [ ] REQ1-1 第 4 段：「且學生仍具有簽到資格，但同一學生…」刪掉「且學生仍具有簽到資格」（D6）。

### 驗收準則

- [ ] 【定位驗證】：「當次點名場次指定的上課地點」改成「當次點名場次指定的教室」；「場次指定地點之間的距離」改成「場次指定教室之間的距離」（D5）。
- [ ] 【定位驗證】最後一句的「。。」改成「。」。
- [ ] 【按鈕狀態】改成三種狀態（D3）：
  > 目前沒有開放中的場次時，顯示灰色「簽到」且無法點擊。場次開放且尚未簽到時，啟用「簽到」。場次開放且已簽到時，顯示綠色「已簽到」且無法點擊。
- [ ] 【身分與場次核對】第 1 段：「依登入學號核對當下有效的修課名單」改成「依登入學號核對課程的修課名單」（D6）。
- [ ] 【身分與場次核對】第 2 段：改成「若場次在定位期間結束，系統應於儲存時重新驗證，顯示場次未開放，並結束本次簽到流程，不新增出席紀錄。」（刪掉學生被移出名單的情況，D6）
- [ ] 【重複提交】第 2 段：「若場次仍為開放狀態、學生仍具有簽到資格，且已有出席紀錄」刪掉「學生仍具有簽到資格」（D6）。
- [ ] 【重複提交】第 3 段：「若場次已結束或學生已不具資格」改成「若場次已結束」（D6）。

### 活動圖

- [ ] 圖裡如果有 venue 或「上課地點」的字樣，改成 classroom／教室（D5）。
- [ ] 圖說：「即使學生仍看得到課程卡片，系統也須先確認場次開放」不用改。「場次結束」這類敘述要符合 D2：場次不存在，也算未開放。
- [ ] 儲存前重新驗證的部分，拿掉「是否仍在名單上」的判斷和它的失敗分支（對應 UCD 8d），只留「場次是否仍開放」和「是否已有紀錄」（D6）。
- [ ] 圖說：「以提交當下的名單核對資格」改成「以修課名單核對資格」；「寫入時再核對場次與名單」改成「寫入時再核對場次」（D6）。

### UCD（Use Case Description）

- [ ] **Brief Description**：「distance from the designated venue」改成「distance from the designated classroom」（D5）。
- [ ] **Brief Description**：「rechecks the session status, student eligibility, and existence of an attendance record」改成「rechecks the session status and the existence of an attendance record」（D6）。
- [ ] **Normal Flow 第 3 步**：「the session roster, which reflects the currently effective course roster」改成「the course roster」，避免讓人以為場次有自己的一份名單（D6）。
- [ ] **Normal Flow 第 8 步**：刪掉「verifies that the student remains on the session roster,」（D6）。
- [ ] **Normal Flow 第 7 步**：「the venue assigned to the selected attendance session」改成「the classroom assigned to the selected attendance session」（D5）。
- [ ] **2a**：「has not yet opened or has already closed」改成「has not opened, has closed, or no longer exists」（D2：場次被刪除的情況也算）。
- [ ] **3a**：「session roster」改成「course roster」（D6）。
- [ ] **8b、8c**：刪掉「the student remains on the session roster,」（D6）。
- [ ] **8d**：整條刪除（D6：點名期間名單不會變，學生不可能在儲存前被移出）。
- [ ] **7a**：「the venue assigned to」改成「the classroom assigned to」（D5）。
- [ ] **8a**：「is no longer open」改成「is no longer open or no longer exists」（D2）。

### CRC

- [ ] **CRC 2 AttendanceSession**
  - 屬性：`venueLatitude` 改成 `classroomLatitude`，`venueLongitude` 改成 `classroomLongitude`（D5）。如果要在卡片上顯示教室名稱，再加 `classroomName: String`（程式裡已經有）。
  - 責任：「distance to the venue」改成「distance to the classroom」（D5）。
  - 責任：刪掉 `open()` 和 `voidSession()`（D2：建立場次就是開放；作廢是刪除場次，由管理場次的一方執行，不是場次自己的責任），只保留 `close()`。
  - 背面 Aggregation (has-parts)：從「（無）」改成 AttendanceRecord（D4）。
  - 責任：「In recordCheckIn, recheck status and eligibility at write time」改成「In recordCheckIn, recheck status at write time」（D6）。對應的 Collaborators 拿掉 CourseRoster（`recordCheckIn` 不再查名單；`isEligible` 那一列仍保留 CourseRoster）。
- [ ] **CRC 3 AttendanceRecord**：背面 Association 加註「生命週期依附 AttendanceSession，場次刪除時一併刪除」（D4）。
- [ ] **CRC 5**：標題「AttendanceSubmission Controller」中間多了一個空格，改成「AttendanceSubmissionController」。
- [ ] **CRC 6 CourseRoster**：「test whether the authenticated student is on the course roster currently in effect」改成「test whether the authenticated student is on the course roster」（D6）。

### 類別圖

- [ ] AttendanceSession 的屬性：venue 開頭的改成 classroom 開頭（D5），並加上 D5 的說明文字。
- [ ] AttendanceSession 的操作：刪掉 `open()`、`voidSession()`（D2）。
- [ ] 補上 `CheckInResult «dataType»` 的框（D1）。SessionStatus、CheckInStatus 不畫框，值用大括號寫在屬性後面（D7，寫法見第二節）。圖說加上第二節那段說明。
- [ ] AttendanceSession 和 AttendanceRecord 之間改成組合關係（D4）。

### 實例循序圖

- [ ] 訊息或註解裡如果有 venue 的字樣，改成 classroom（D5）。
- [ ] 寫入階段如果有 `recordCheckIn` 呼叫 `CourseRoster.contains()` 的訊息，刪掉（D6）。
- [ ] 圖說：「寫入時再次核對場次與資格」改成「寫入時再次核對場次」（D6）。

### 狀態機圖

- [ ] 重畫（D2）：

  ```
  ● ──open()──▶ [Open] ──close()──▶ [Closed] ──delete()──▶ ◉
                   └──────────────delete()──────────────────▲
  ```

- [ ] 圖說刪掉 Prepared、Voided 的敘述，以及「實作待核對：若允許事後作廢已結束的場次，應另存行政作廢決定並保留原出席紀錄」這段（和 D4 矛盾）。
- [ ] 圖說加上：
  > 場次於教師開始點名時建立；課程沒有 OPEN 場次時，即視為點名未開放。open()、close()、delete() 由教師端用例觸發，不在 UC-01 範圍，本圖用來說明 isOpen() 的判斷依據。刪除場次時，所屬的出席紀錄一併刪除。

---

## 四、程式修改紀錄

### 已完成

- [x] `index.html` 簽到按鈕的說明改成三種狀態（D3）。
- [x] `js/attendance-session.js` 的 `SessionStatus` 只保留 `OPEN`、`CLOSED`（D2）。
- [x] `js/attendance-session.js`、`js/attendance-page.js`、`index.html` 裡的 venue 全部改成 classroom（D5）：`classroomName`、`classroomLatitude`、`classroomLongitude`、`setClassroomForAll`、`DEFAULT_CLASSROOM`、`data-classroom-*`、`.classroom-demo`。
- [x] 後端建置：加入 Maven Wrapper（`backend/mvnw`、`mvnw.cmd`，不用另外裝 Maven），資料庫用 H2 檔案模式（D8）。
- [x] 後端 UC-01：`checkin` 套件的 entity、`AttendanceSubmissionController`（`/check-in/start`、`/check-in`），以及 33 個自動測試，涵蓋 Normal Flow、2a、3a、4a、6a、7a、8a、8b。
- [x] 出席紀錄的 (session_id, student_id) 加 unique constraint，另外儲存時鎖住場次那一列；8 個請求同時送出，只會留下一筆紀錄。
- [x] 出席紀錄對場次的外鍵設 `ON DELETE CASCADE`（D4）。
- [x] 簽到時間由後端產生（台北時區，取到秒），不採用手機傳來的時間。
- [x] 展示用資料：空資料庫會自動建立兩門課和修課名單（`DemoDataLoader`），教師端 API 可以開放、結束、刪除場次。
- [x] 後端 `recordCheckIn` 儲存時只重新檢查場次狀態和既有紀錄，不再查名單（D6）。
- [x] 連線版前端 `app.html`（電腦版）：登入頁（Portal／展示登入）、學生「我的課程」與簽到（先 `start`，收到 `READY` 才定位，再 `complete`，結果顯示在原卡片）、教師開啟／結束／作廢點名與簽到名單。後端直接提供這些檔案，前端和 API 同一個網址。
- [x] 介面原型的樣式搬到 `css/app.css`，原型和連線版共用；原型畫面不變，GitHub Pages 照常可看。
- [x] 本機展示模式下，學生頁有「示範定位」選單，可用模擬位置測試在教室內、外與精度不足；後端照常驗證。
- [x] 教師端做到和原型一樣（2026-12-09）：我的授課課程（依最近點名排序、已封存區）、建立課程、課程詳情的點名表（✓／×／—、已移出灰色）、編輯模式（新增、移出、復原學生，作廢場次）、匯入名單（.xlsx／.csv，合併或覆蓋）、產出報表（CSV）、封存課程。
- [x] D6 實作：點名開放期間，後端拒絕任何名單修改與封存（409），課程詳情頁的「編輯」「匯入」「封存」停用並顯示原因；沒有補登功能。開啟點名和修改名單都先鎖住名單那一列，兩者不會交錯。
- [x] 學生「紀錄」按鈕（View My Attendance History）：列出開放時自己在名單上的場次，顯示已簽到／未簽到與時間；已封存的課程放在「已封存課程」區。
- [x] 展示資料改成像真的：陳老師 3 門進行中的課＋1 門已封存，系統分析與設計有 10 位學生、5 次過去的點名（含中途加選與退選的學生）；另有張老師的統計學，讓學生端有別的老師的課。
- [x] 系統分析與設計的展示名單增加 10 位假學生（共 20 位修課、1 位已移出）。組員可以把自己的學號姓名寫在 `backend/demo-local-students.csv`（欄位：學號,姓名；已加入 .gitignore，不進公開 repo），空資料庫建立展示資料時會一起加入這門課，並有過去 5 次的簽到紀錄。
- [x] 自動測試增加到 50 個（名單編輯、匯入、D6 鎖定、封存、出席紀錄、xlsx 解析與 XXE 防護）。
- [x] 登入：`AuthController`、`PortalOAuthClient`、`PortalUserInfo`、`RoleResolver`、`DemoLoginController` 的 TODO 步驟 2～9 全部完成，`/auth/me`、`/auth/logout` 可以使用。

### 待辦

- [ ] 定位精度上限暫時放寬為 150 公尺（`application.properties` 的 `attendance.max-accuracy-meters`），報告展示後改回設計值 50。
- [ ] 手機版簽到頁：舊的原型（`js/attendance-page.js`）已移除，之後要做時直接接後端 API。
- [ ] 實際用 Portal 測試登入：client id／secret 已申請。第一次測試 Portal 回「指定的 Redirect URI 與系統上的設定不同」，要確認 Portal 後台哪個欄位是 redirect URI（應填 `http://localhost:8080/auth/callback`）。
- [ ] 舊的本機資料庫（`backend/data/`）是舊版展示資料，不會自動換成新的展示資料；要看到新的展示資料，停掉後端後把 `backend/data` 改名或刪掉再啟動。
- [ ] 手機版示範下拉選單的標籤「示範：本場次上課館舍」要不要改成「本場次教室」：選單選的是館舍，因為座標只到館舍中心點（見 D5 第 4 點），所以目前保留「館舍」。
