package tw.edu.ncu.attendance.checkin;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 讀取教師上傳的修課名單檔（實作用，不畫進類別圖）。
 *
 * 支援 Excel（.xlsx）與 CSV。欄位：學號、姓名。
 * - 第一列有「學號」字樣時當成標題列，依標題找欄位；沒有標題列時第 1 欄是學號、第 2 欄是姓名。
 * - 學號一律當文字處理，保留前導零（Excel 儲存格要設成文字，前導零才會留在檔案裡）。
 * - CSV 先試 UTF-8，不是 UTF-8 時改用 Big5（MS950），因為中文版 Excel 另存 CSV 預設是 Big5。
 * - .xlsx 是 zip 裡的 XML，直接用 JDK 讀，不另外加套件；XML 解析關閉 DTD，避免 XXE。
 */
public final class RosterFileParser {

    /** 學號：英數字 5～20 碼。 */
    public static final Pattern STUDENT_ID = Pattern.compile("[0-9A-Za-z]{5,20}");

    private static final int MAX_UNZIPPED_BYTES = 20 * 1024 * 1024;
    private static final int MAX_ROWS = 2000;

    public record Row(String studentId, String name) {
    }

    /** 檔案內容有問題時丟出，訊息可直接顯示給教師。 */
    public static class InvalidRosterFileException extends RuntimeException {
        public InvalidRosterFileException(String message) {
            super(message);
        }
    }

    private RosterFileParser() {
    }

    public static List<Row> parse(String filename, byte[] content) {
        String lower = filename == null ? "" : filename.toLowerCase();
        List<List<String>> table;
        if (lower.endsWith(".xlsx")) {
            table = readXlsx(content);
        } else if (lower.endsWith(".csv") || lower.endsWith(".txt")) {
            table = readCsv(decode(content));
        } else if (lower.endsWith(".xls")) {
            throw new InvalidRosterFileException("不支援舊版 Excel（.xls），請另存成 .xlsx 或 CSV。");
        } else {
            throw new InvalidRosterFileException("請上傳 Excel（.xlsx）或 CSV 檔。");
        }
        return toRows(table);
    }

    static List<Row> toRows(List<List<String>> table) {
        int idCol = 0;
        int nameCol = 1;
        int start = 0;
        if (!table.isEmpty()) {
            List<String> header = table.get(0);
            int foundId = indexOfContaining(header, "學號");
            if (foundId >= 0) {
                idCol = foundId;
                int foundName = indexOfContaining(header, "姓名");
                nameCol = foundName >= 0 ? foundName : -1;
                start = 1;
            }
        }
        List<Row> rows = new ArrayList<>();
        List<String> bad = new ArrayList<>();
        for (int i = start; i < table.size(); i++) {
            List<String> line = table.get(i);
            String id = cell(line, idCol);
            String name = nameCol >= 0 ? cell(line, nameCol) : "";
            if (id.isEmpty() && name.isEmpty()) {
                continue;
            }
            if (!STUDENT_ID.matcher(id).matches()) {
                bad.add("第 " + (i + 1) + " 列「" + truncate(id) + "」");
                continue;
            }
            rows.add(new Row(id, name.isEmpty() ? null : truncate(name)));
        }
        if (!bad.isEmpty()) {
            throw new InvalidRosterFileException("有學號格式不正確，請修正後再匯入："
                    + String.join("、", bad.subList(0, Math.min(5, bad.size())))
                    + (bad.size() > 5 ? " 等 " + bad.size() + " 列" : ""));
        }
        if (rows.isEmpty()) {
            throw new InvalidRosterFileException("檔案裡沒有學生資料。");
        }
        if (rows.size() > MAX_ROWS) {
            throw new InvalidRosterFileException("名單超過 " + MAX_ROWS + " 人，請確認檔案內容。");
        }
        return rows;
    }

    private static int indexOfContaining(List<String> header, String word) {
        for (int i = 0; i < header.size(); i++) {
            if (header.get(i).contains(word)) {
                return i;
            }
        }
        return -1;
    }

    private static String cell(List<String> line, int col) {
        return col < line.size() && line.get(col) != null ? line.get(col).strip() : "";
    }

    private static String truncate(String s) {
        return s.length() > 50 ? s.substring(0, 50) : s;
    }

    // ---------- CSV ----------

    static String decode(byte[] content) {
        int offset = content.length >= 3 && (content[0] & 0xFF) == 0xEF && (content[1] & 0xFF) == 0xBB
                && (content[2] & 0xFF) == 0xBF ? 3 : 0;
        ByteBuffer buf = ByteBuffer.wrap(content, offset, content.length - offset);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(buf).toString();
        } catch (CharacterCodingException notUtf8) {
            return new String(content, Charset.forName("MS950"));
        }
    }

    /** 簡單的 CSV：逗號分隔，雙引號包住的欄位可含逗號與換行，"" 代表一個雙引號。 */
    static List<List<String>> readCsv(String text) {
        List<List<String>> table = new ArrayList<>();
        List<String> line = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
                    field.append('"');
                    i++;
                } else if (c == '"') {
                    quoted = false;
                } else {
                    field.append(c);
                }
            } else if (c == '"') {
                quoted = true;
            } else if (c == ',' || c == '\t') {
                line.add(field.toString());
                field.setLength(0);
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    i++;
                }
                line.add(field.toString());
                field.setLength(0);
                table.add(line);
                line = new ArrayList<>();
            } else {
                field.append(c);
            }
        }
        if (field.length() > 0 || !line.isEmpty()) {
            line.add(field.toString());
            table.add(line);
        }
        return table;
    }

    // ---------- XLSX ----------

    static List<List<String>> readXlsx(byte[] content) {
        Map<String, byte[]> parts = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            int total = 0;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                boolean wanted = name.equals("xl/sharedStrings.xml") || name.equals("xl/workbook.xml")
                        || name.equals("xl/_rels/workbook.xml.rels") || name.startsWith("xl/worksheets/sheet");
                if (!wanted) {
                    continue;
                }
                byte[] data = readLimited(zip, MAX_UNZIPPED_BYTES - total);
                total += data.length;
                parts.put(name, data);
            }
        } catch (IOException e) {
            throw new InvalidRosterFileException("無法讀取這個 Excel 檔，請確認是 .xlsx 格式。");
        }

        String sheetPath = firstSheetPath(parts);
        if (sheetPath == null || !parts.containsKey(sheetPath)) {
            throw new InvalidRosterFileException("無法讀取這個 Excel 檔，請確認是 .xlsx 格式。");
        }
        List<String> shared = parts.containsKey("xl/sharedStrings.xml")
                ? sharedStrings(parse(parts.get("xl/sharedStrings.xml")))
                : List.of();

        Document sheet = parse(parts.get(sheetPath));
        List<List<String>> table = new ArrayList<>();
        NodeList rows = sheet.getElementsByTagNameNS("*", "row");
        for (int i = 0; i < rows.getLength(); i++) {
            TreeMap<Integer, String> cells = new TreeMap<>();
            NodeList cs = ((Element) rows.item(i)).getElementsByTagNameNS("*", "c");
            int next = 0;
            for (int j = 0; j < cs.getLength(); j++) {
                Element c = (Element) cs.item(j);
                int col = c.hasAttribute("r") ? columnIndex(c.getAttribute("r")) : next;
                next = col + 1;
                cells.put(col, cellValue(c, shared));
            }
            List<String> line = new ArrayList<>();
            if (!cells.isEmpty()) {
                for (int col = 0; col <= cells.lastKey(); col++) {
                    line.add(cells.getOrDefault(col, ""));
                }
            }
            table.add(line);
        }
        return table;
    }

    /** 活頁簿的第一個工作表（依 workbook.xml 的順序）。 */
    private static String firstSheetPath(Map<String, byte[]> parts) {
        if (parts.containsKey("xl/workbook.xml") && parts.containsKey("xl/_rels/workbook.xml.rels")) {
            Element firstSheet = (Element) parse(parts.get("xl/workbook.xml"))
                    .getElementsByTagNameNS("*", "sheet").item(0);
            if (firstSheet != null) {
                String relId = firstSheet.getAttributeNS(
                        "http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id");
                NodeList rels = parse(parts.get("xl/_rels/workbook.xml.rels"))
                        .getElementsByTagNameNS("*", "Relationship");
                for (int i = 0; i < rels.getLength(); i++) {
                    Element rel = (Element) rels.item(i);
                    if (rel.getAttribute("Id").equals(relId)) {
                        String target = rel.getAttribute("Target");
                        return target.startsWith("/") ? target.substring(1) : "xl/" + target;
                    }
                }
            }
        }
        return parts.containsKey("xl/worksheets/sheet1.xml") ? "xl/worksheets/sheet1.xml" : null;
    }

    private static List<String> sharedStrings(Document doc) {
        List<String> list = new ArrayList<>();
        NodeList items = doc.getElementsByTagNameNS("*", "si");
        for (int i = 0; i < items.getLength(); i++) {
            list.add(text((Element) items.item(i)));
        }
        return list;
    }

    private static String cellValue(Element c, List<String> shared) {
        String type = c.getAttribute("t");
        if ("inlineStr".equals(type)) {
            Node is = c.getElementsByTagNameNS("*", "is").item(0);
            return is == null ? "" : text((Element) is);
        }
        Node v = c.getElementsByTagNameNS("*", "v").item(0);
        String raw = v == null ? "" : v.getTextContent();
        if ("s".equals(type)) {
            try {
                return shared.get(Integer.parseInt(raw.trim()));
            } catch (RuntimeException e) {
                return "";
            }
        }
        if (type.isEmpty() || "n".equals(type)) {
            // 數字儲存格：113403001 可能存成 1.13403001E8，轉回一般寫法
            try {
                return new BigDecimal(raw.trim()).stripTrailingZeros().toPlainString();
            } catch (NumberFormatException e) {
                return raw;
            }
        }
        return raw;
    }

    /** 串起 &lt;t&gt; 文字（略過注音等 &lt;rPh&gt; 內容）。 */
    private static String text(Element e) {
        StringBuilder sb = new StringBuilder();
        NodeList ts = e.getElementsByTagNameNS("*", "t");
        for (int i = 0; i < ts.getLength(); i++) {
            Node t = ts.item(i);
            if (!"rPh".equals(t.getParentNode().getLocalName())) {
                sb.append(t.getTextContent());
            }
        }
        return sb.toString();
    }

    /** "C12" → 2 */
    static int columnIndex(String ref) {
        int col = 0;
        for (char ch : ref.toCharArray()) {
            if (ch < 'A' || ch > 'Z') {
                break;
            }
            col = col * 26 + (ch - 'A' + 1);
        }
        return col - 1;
    }

    private static Document parse(byte[] xml) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setXIncludeAware(false);
            f.setExpandEntityReferences(false);
            DocumentBuilder b = f.newDocumentBuilder();
            return b.parse(new ByteArrayInputStream(xml));
        } catch (Exception e) {
            throw new InvalidRosterFileException("無法讀取這個 Excel 檔，請確認是 .xlsx 格式。");
        }
    }

    private static byte[] readLimited(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (out.size() + n > limit) {
                throw new InvalidRosterFileException("檔案太大，請確認內容。");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
