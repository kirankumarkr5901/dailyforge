package com.dailyforge.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

class XlsxWriterTest {

    @Test
    void writesAWorkbookWithATabPerSheetAndTextNeverAsAFormula() throws Exception {
        byte[] file = XlsxWriter.write(List.of(
                new XlsxWriter.Sheet("Food log", List.of("Food", "Kcal"),
                        List.of(List.of("=SUM(A1) <egg> & toast", 320))),
                new XlsxWriter.Sheet("Runs", List.of("Km"), List.of())));
        Map<String, String> parts = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(file))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                parts.put(e.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        assertThat(parts).containsKeys("[Content_Types].xml", "xl/workbook.xml", "xl/worksheets/sheet1.xml", "xl/worksheets/sheet2.xml");
        assertThat(parts.get("xl/workbook.xml")).contains("name=\"Food log\"").contains("name=\"Runs\"");
        String sheet = parts.get("xl/worksheets/sheet1.xml");
        assertThat(sheet).contains("=SUM(A1) &lt;egg&gt; &amp; toast").doesNotContain("<f>").contains("<v>320</v>");
    }

    @Test
    void sheetNamesFollowExcelsRules() {
        List<String> used = new ArrayList<>();
        assertThat(XlsxWriter.sheetName("Weight & measurements / scale [all]", used)).hasSizeLessThanOrEqualTo(31).doesNotContain("/", "[");
        assertThat(XlsxWriter.sheetName("Runs", used)).isEqualTo("Runs");
        assertThat(XlsxWriter.sheetName("runs", used)).isEqualTo("runs 2");
    }
}
