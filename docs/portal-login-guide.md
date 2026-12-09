# NCU Portal 登入串接教學

> **2026-12-09 更新**：`backend/` 裡的 TODO 步驟 2～9 已經全部寫好，並有自動測試（`backend/src/test/java/.../auth/`）。
> 這份教學可以當作閱讀程式的說明。還沒做的只有「用真的 Portal 測試」：需要向電算中心申請 client id／secret。

這份教學搭配 `backend/` 裡的程式架構。每個檔案裡都有 `TODO 步驟 N` 註解，照下面的順序一步一步完成。
程式碼裡已經寫好的部分（設定檔、資料類別）不用動，你要寫的是 `throw new UnsupportedOperationException("TODO …")` 那幾行。

---

## 0. 先搞懂 OAuth 在做什麼（5 分鐘）

**目標**：讓使用者用中大 Portal 帳密登入你的網站，但你的網站**永遠不會看到使用者的密碼**。

把它想成「去櫃台換證件」：

| 角色 | 比喻 |
|---|---|
| 使用者 | 訪客 |
| 你的網站（client） | 想知道訪客是誰的店家 |
| NCU Portal | 發證件的學校櫃台 |
| client id / secret | 店家向學校登記過的「店家證」 |
| authorization code | 櫃台給訪客的「一次性號碼牌」 |
| access token | 店家拿號碼牌換到的「查詢權限」 |

流程只有四步：

```
1. 你的網站把使用者送去 Portal          （瀏覽器轉址）
2. 使用者在 Portal 登入、按「同意」
3. Portal 把使用者送回你的網站，網址上帶一個 code
4. 你的後端拿 code + client secret 去 Portal 換 token，再用 token 拿使用者資料
```

第 4 步是「後端對後端」，瀏覽器看不到，所以 client secret 不會外洩。這就是為什麼這件事一定要在 Java 後端做，不能寫在前端 JavaScript。

---

## 參考專案：別人怎麼做

[Mminniehuang/ncu-course-assistant](https://github.com/Mminniehuang/ncu-course-assistant) 是一個用 Node.js（Express）串 NCU Portal 的學生專案。
登入的部分全在 [backend/server.js](https://github.com/Mminniehuang/ncu-course-assistant/blob/main/backend/server.js) 第 27～67 行，三步和我們的架構一模一樣，可以拿來對照參數：

| 我們的方法 | 參考專案 server.js |
|---|---|
| `buildAuthorizationUrl`（組登入網址） | 第 27～31 行 |
| `exchangeCodeForToken`（換 token） | 第 38～45 行 |
| `fetchUserInfo`（拿使用者資料） | 第 48～50 行 |

從它的程式可以確定幾件 Portal 文件沒寫的事（程式中有直接讀這些欄位，看起來有接通過，但 repo 沒有截圖或說明可以證明）：

- token 回應的欄位叫 `access_token`
- 拿使用者資料用 `Authorization: Bearer <token>`
- `academyRecords` 看起來是**單一物件**：`academyRecords.name` 是系所名稱、`academyRecords.grad` 的第一個字是年級
- redirect URI 用 `http://localhost:3000/auth/callback`，表示 Portal 應該接受 localhost

**不要照抄的地方**（也是面談可以講的設計理由）：

| 參考專案的做法 | 問題 | 我們怎麼做 |
|---|---|---|
| 沒有 `state` | CSRF：別人可以讓你登入成他的帳號 | 步驟 2 產生、callback【B】比對 |
| 前端看到 `?login=success` 就存 `localStorage` 當作已登入 | 任何人在網址自己加 `?login=success` 就「登入」了 | 前端一律問後端 `/auth/me` |
| `console.log` 整包 Portal 資料、整包存進 Session | 個資外洩風險 | 只存 `CurrentUser` 需要的欄位 |
| 沒要 `faculty-records` | 分不出老師 | `RoleResolver` |
| 沒有登出、登入後沒換 session id | Session 固定攻擊 | 步驟 8、callback【F】 |

它的 README 沒說 Client ID 怎麼申請、是誰申請的。如果認識作者，可以直接問。

---

## 環境準備

1. 安裝 **JDK 17 以上**（你電腦已經有 Java 23，可以直接用）
2. 用 **IntelliJ IDEA**（Community 版免費）開啟 `backend/` 資料夾，它會自動讀 `pom.xml` 下載套件
   - 用 VS Code 的話要裝「Extension Pack for Java」和「Spring Boot Extension Pack」
3. 執行 `AttendanceApplication.java` 的 `main`，看到 `Started AttendanceApplication` 就成功
4. 瀏覽器開 `http://localhost:8080/auth/me`，會看到錯誤頁（因為還沒寫），這是正常的

---

## 建議順序

| 順序 | 步驟 | 檔案 | 需要 Portal 帳號嗎 |
|---|---|---|---|
| 1 | 設定值 | `PortalProperties.java`（已完成，看懂就好） | 否 |
| 2 | **展示登入** | `DemoLoginController.java` → 步驟 9 | 否 |
| 3 | 查詢與登出 | `AuthController.me / logout` → 步驟 8 | 否 |
| 4 | 判斷角色 | `PortalUserInfo`、`RoleResolver` → 步驟 6 | 否 |
| 5 | 組授權網址 | `PortalOAuthClient.buildAuthorizationUrl` → 步驟 3 | 否 |
| 6 | 開始登入 | `AuthController.login` → 步驟 2 | 否（但要真的跳轉需要） |
| 7 | 換 token | `PortalOAuthClient.exchangeCodeForToken` → 步驟 4 | **是** |
| 8 | 拿資料 | `PortalOAuthClient.fetchUserInfo` → 步驟 5 | **是** |
| 9 | 串起來 | `AuthController.callback` → 步驟 3～7 | **是** |

**先做不需要 Portal 帳號的部分**。展示登入做完後，組員就能先開發簽到、點名表，不用等 Portal。

---

## 步驟 9（先做）：本機展示登入

檔案：`DemoLoginController.java`

你要學的東西：**Session**。

- HTTP 本身不記得「你是誰」，每個請求都是獨立的。
- Session 是伺服器幫每個瀏覽器開的一個小置物櫃，靠 cookie 裡的 `JSESSIONID` 認人。
- 登入 = 把 `CurrentUser` 放進置物櫃；之後每個請求都去櫃子裡看有沒有。

會用到的寫法：

```java
// 放進 Session
request.getSession(true).setAttribute(CurrentUser.SESSION_KEY, user);

// 302 轉址
return ResponseEntity.status(HttpStatus.FOUND)
        .location(URI.create("/"))
        .build();
```

**怎麼確認寫對了**：瀏覽器開 `http://localhost:8080/auth/demo-login?as=student`，會被轉到首頁。
（首頁目前是空的沒關係，下一步做完 `/auth/me` 就能看到結果。）

---

## 步驟 8：查詢目前使用者、登出

檔案：`AuthController.java` 的 `me()` 和 `logout()`

```java
CurrentUser user = (CurrentUser) session.getAttribute(CurrentUser.SESSION_KEY);
```

**怎麼確認**：
1. 開 `/auth/demo-login?as=teacher` → 再開 `/auth/me`，看到 JSON 裡 `"roles":["TEACHER"]`
2. 用 Postman 或瀏覽器開發者工具送 `POST /auth/logout` → 再開 `/auth/me` 變成 401

到這裡你已經有一個能用的登入系統骨架了。

---

## 步驟 6：判斷學生或老師

檔案：`PortalUserInfo.java`、`RoleResolver.java`

`JsonNode` 是 Jackson 的「任意 JSON」型別，判斷有沒有內容：

```java
node != null && !node.isNull() && !node.isEmpty()
```

**怎麼確認**：寫一個單元測試（`src/test/java/.../RoleResolverTest.java`），自己造幾個 `PortalUserInfo` 丟進去：

```java
ObjectMapper om = new ObjectMapper();
JsonNode faculty = om.readTree("{\"unit\":\"資管系\",\"occupation\":\"教授\"}");
PortalUserInfo teacher = new PortalUserInfo(1L, "t001", "陳老師", null, null, null, faculty);
assertEquals(Set.of(UserRole.TEACHER), new RoleResolver().resolve(teacher));
```

至少測四種：只有學籍、只有教職員資料、兩個都有、兩個都沒有。

組內要決定：**「有教職員資料」就算老師嗎？** 行政人員也有教職員資料。專題可以先簡化，但要寫進報告的「尚待確認事項」。

---

## 步驟 3：組授權網址

檔案：`PortalOAuthClient.buildAuthorizationUrl`

會用到 Spring 的網址組裝工具：

```java
UriComponentsBuilder.fromUriString("https://example.com/path")
        .queryParam("a", "1")
        .queryParam("b", "hello world")
        .encode()
        .toUriString();
// → https://example.com/path?a=1&b=hello%20world
```

Portal 規定 **多個 scope 用空白隔開**。

**怎麼確認**：寫單元測試，檢查組出來的網址包含 `response_type=code`、`client_id=...`、`scope=identifier%20chinese-name...`。
不用連網路就能測。

---

## 步驟 2：開始登入

檔案：`AuthController.login`

產生安全的隨機字串：

```java
byte[] bytes = new byte[32];
new SecureRandom().nextBytes(bytes);
String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
```

**怎麼確認**：開 `http://localhost:8080/auth/login`。
- 還沒設 client id → 應該看到你寫的 503 訊息
- 設了 → 會跳到 Portal 登入頁（網址列可以看到你組的參數）

---

## 申請 Portal 應用程式（步驟 4 之前一定要做）

依電算中心 Java 範例的說明：**要用教職員帳號**登入 Portal → 新增應用程式 → 選 OAuth2 驗證，才會拿到 Client ID 和 Client Secret。

所以**學生自己無法申請，要請陳老師幫忙**。申請時要填：

| 欄位 | 填什麼 |
|---|---|
| 驗證方式 | OAuth2 |
| Redirect URI | `http://localhost:8080/auth/callback`（本機開發用） |
| 需要的資料 | identifier、chinese-name、student-id、academy-records、faculty-records |

⚠ 文件沒說 Portal 接不接受 `http://localhost` 的 redirect URI（電算中心範例是用 localhost，應該可以）。如果被拒，問電算中心。

拿到後**不要寫進任何檔案**，用環境變數帶進去。PowerShell：

```powershell
$env:PORTAL_CLIENT_ID = "你的ID"
$env:PORTAL_CLIENT_SECRET = "你的Secret"
```

設完在同一個視窗啟動程式；IntelliJ 則在 Run Configuration 的 Environment variables 填。

測試階段可以先把 `application.properties` 三個網址的 `portal.ncu.edu.tw` 換成測試機 `portal-preview.cc.ncu.edu.tw`（電算中心範例用的），確定能跑再換回正式機。

---

## 步驟 4：用 code 換 token

檔案：`PortalOAuthClient.exchangeCodeForToken`

這是最容易卡關的一步。Portal 文件規定兩件事，漏掉任何一個都會失敗：

1. Client ID / Secret 用 **HTTP Basic 認證**送（`h.setBasicAuth(id, secret)`）
2. 一定要加 **`Accept: application/json`**

**第一次先拿原始字串印出來**：

```java
String raw = restClient.post() /* ... */ .retrieve().body(String.class);
System.out.println("token response = " + raw);
```

看到 `access_token` 之後，再改成 `.body(PortalTokenResponse.class)`。

| 錯誤 | 通常是 |
|---|---|
| 401 Unauthorized | client id / secret 錯，或沒用 Basic 認證 |
| 400 invalid_grant | code 已經用過（code 只能用一次）、過期，或 `redirect_uri` 和步驟 3 的不一樣 |
| 回傳 HTML 不是 JSON | 忘了加 `Accept: application/json` |

---

## 步驟 5：拿使用者資料

檔案：`PortalOAuthClient.fetchUserInfo`

```java
.headers(h -> h.setBearerAuth(accessToken))
```

一樣先印原始 JSON 看一次。重點確認：

- 欄位名稱和 `PortalUserInfo` 一樣嗎？（文件寫 camelCase，例如 `chineseName`；參考專案也是讀 `chineseName`、`identifier`）
- `academyRecords` 參考專案當成單一物件用，確認你拿到的也是；`facultyRecords` 沒人用過，要特別看清楚是物件還是陣列
- 用學生帳號、老師帳號各登入一次，比較差異

⚠ 印出來的內容是真的個資，確認完就刪掉那行 `println`，也不要截圖貼到 GitHub。

---

## 步驟 3～7：串起 callback

檔案：`AuthController.callback`，照註解 A～H 寫。最重要的兩個安全檢查：

1. **【B】比對 state**：不一樣就拒絕。
2. **【F】登入後換新的 session id**：防止別人事先塞一個 session id 給你，等你登入後共用。

```java
request.changeSessionId();   // 需要在參數加 HttpServletRequest request
```

**怎麼確認**：開 `/auth/login` → Portal 登入 → 被轉回首頁 → 開 `/auth/me` 看到自己的名字和角色。

---

## 之後：前端怎麼接

- 登入按鈕改成連到 `/auth/login`
- 頁面載入時 `fetch('/auth/me')`：401 顯示登入頁；有 `STUDENT` 顯示「我的課程」；有 `TEACHER` 顯示「我的授課課程」

⚠ **GitHub Pages 只能放靜態網頁，跑不了 Java**。前後端要放在同一個網址（Session cookie 才帶得過去）。
做法：把 `index.html`、`js/`、`data/` 複製到 `backend/src/main/resources/static/`，Spring Boot 會一起提供。
GitHub Pages 繼續當「介面展示」用。

---

## 報告可以怎麼寫（程式與 UML 對照）

| UML / spec | 程式 |
|---|---|
| Use Case「Sign In via NCU Portal」 | `AuthController.login` + `callback` |
| Actor「NCU Portal」 | `PortalOAuthClient`（唯一和 Portal 溝通的類別） |
| UCD 替代流程「取消授權 → 登入失敗」 | `callback` 的【A】 |
| Student.getStudentId() | `CurrentUser.studentId()`，來自 Portal 的 `studentId` |
| spec「教師角色如何判定」 | `RoleResolver` |
| spec 第 18 頁「本機展示登入」 | `DemoLoginController` |

---

## 參考

- Portal 介接說明：<https://portal.ncu.edu.tw/about/howto>
- 電算中心文件：<https://github.com/ncucc/portal4g-doc>
- 電算中心 Java 範例（用 Spring Security 自動版，可對照）：<https://github.com/ncucc/portal4g-java-oauth-client>
- 學生專案 Node.js 實作（手寫三步，可對照參數）：<https://github.com/Mminniehuang/ncu-course-assistant/blob/main/backend/server.js>
- OAuth 2.0 標準 RFC 6749：<https://datatracker.ietf.org/doc/html/rfc6749>
