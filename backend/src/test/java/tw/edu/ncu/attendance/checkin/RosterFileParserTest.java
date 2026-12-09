package tw.edu.ncu.attendance.checkin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

class RosterFileParserTest {

    @Test
    void readsXlsxWithSharedStringsAndKeepsLeadingZero() throws Exception {
        String shared = "<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<si><t>學號</t></si><si><t>姓名</t></si><si><t>013403041</t></si><si><t>張書豪</t></si>"
                + "<si><t>王小明</t></si></sst>";
        String sheet = "<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>"
                + "<row r=\"1\"><c r=\"A1\" t=\"s\"><v>0</v></c><c r=\"B1\" t=\"s\"><v>1</v></c></row>"
                + "<row r=\"2\"><c r=\"A2\" t=\"s\"><v>2</v></c><c r=\"B2\" t=\"s\"><v>3</v></c></row>"
                + "<row r=\"3\"><c r=\"A3\"><v>1.13403001E8</v></c><c r=\"B3\" t=\"s\"><v>4</v></c></row>"
                + "</sheetData></worksheet>";
        List<RosterFileParser.Row> rows = RosterFileParser.parse("名單.xlsx", zip(
                "xl/sharedStrings.xml", shared, "xl/worksheets/sheet1.xml", sheet));
        assertThat(rows).containsExactly(
                new RosterFileParser.Row("013403041", "張書豪"),
                new RosterFileParser.Row("113403001", "王小明"));
    }

    @Test
    void rejectsXmlWithDoctype() throws Exception {
        String evil = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]>"
                + "<worksheet><sheetData><row><c t=\"inlineStr\"><is><t>&e;</t></is></c></row></sheetData></worksheet>";
        assertThatThrownBy(() -> RosterFileParser.parse("x.xlsx", zip("xl/worksheets/sheet1.xml", evil)))
                .isInstanceOf(RosterFileParser.InvalidRosterFileException.class);
    }

    @Test
    void csvWithoutHeaderUsesFirstTwoColumns() {
        List<RosterFileParser.Row> rows = RosterFileParser.parse("a.csv",
                "﻿113403001,王小明\n\"113403002\",\"林, 小美\"\n\n".getBytes(StandardCharsets.UTF_8));
        assertThat(rows).containsExactly(
                new RosterFileParser.Row("113403001", "王小明"),
                new RosterFileParser.Row("113403002", "林, 小美"));
    }

    private static byte[] zip(String... nameAndContent) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (int i = 0; i < nameAndContent.length; i += 2) {
                zip.putNextEntry(new ZipEntry(nameAndContent[i]));
                zip.write(nameAndContent[i + 1].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
