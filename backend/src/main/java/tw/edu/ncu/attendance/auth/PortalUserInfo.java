package tw.edu.ncu.attendance.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * 【步驟 5 會用到】使用者資料端點（/apis/oauth/v1/info）回傳的 JSON
 *
 * 欄位名稱取自 Portal 介接文件的 OAuthAuthorizedData（JSON 用 camelCase）：
 *   id, identifier, chineseName, englishName, gender, birthday, personalId,
 *   studentId, email, emailVerified, mobilePhone, mobilePhoneVerified,
 *   academyRecords, facultyRecords, alumnusRecords, delegator
 *
 * 這裡只留點名系統需要的欄位。注意：
 *   - 使用者可以拒絕提供某些資料 → 對應欄位可能是 null，程式要能處理 null。
 *   - studentId / academyRecords 只有學生有；facultyRecords 只有教職員有。
 *
 * academyRecords / facultyRecords 先用 JsonNode（「任意 JSON」）接：
 *   Portal 文件沒說它們是「一筆物件」還是「陣列」。
 *   參考專案 Mminniehuang/ncu-course-assistant（backend/server.js 第 77～80 行）
 *   用 academyRecords.name、academyRecords.grad 直接讀 → 看起來是「單一物件」：
 *     academyRecords.name  系所名稱
 *     academyRecords.grad  年級相關，該專案取「第一個字」當年級（例如 "3…" → 三年級）
 *   facultyRecords 該專案沒用到，格式仍未知。
 *   等你實際拿到一次回應（學生、老師各一次）確認格式後，
 *   可以改成自己定義的 record（例如 AcademyRecord(String name, String grad, ...)）。
 *   寫判斷時陣列、物件兩種都能處理最保險（isEmpty() 對兩者都有效）。
 *
 *   文件列出的子欄位：
 *     academyRecords：name, studySystemNo, degreeKindNo, didGroup, grad, studentStatus
 *     facultyRecords：unit, unitNo, tunitNo, occupation, emTypeNo, esTypeNo
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PortalUserInfo(
        Long id,
        String identifier,
        String chineseName,
        String studentId,
        String email,
        JsonNode academyRecords,
        JsonNode facultyRecords
) {

    /** 有學籍資料 → 是學生。 */
    public boolean hasAcademyRecords() {
        return hasContent(academyRecords);
    }

    /** 有教職員資料 → 是教職員（可能是老師）。 */
    public boolean hasFacultyRecords() {
        return hasContent(facultyRecords);
    }

    /**
     * JsonNode 的「空」有三種：Java null、JSON null（isNull()）、空陣列／空物件（isEmpty()）。
     * 三種都排除才算有資料。陣列和物件兩種格式都能處理。
     */
    private static boolean hasContent(JsonNode node) {
        return node != null && !node.isNull() && !node.isEmpty();
    }
}
