package com.example.briefdrop.conversion;

import com.example.briefdrop.service.SvgSanitizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Comment;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiOutputBuilderTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final SvgSanitizer svgSanitizer = new SvgSanitizer();
    private final ConversionValidator validator = new ConversionValidator();
    private final AiOutputBuilder builder = new AiOutputBuilder(objectMapper, svgSanitizer, validator);

    @Test
    void xlsxMarksWarnedCellsYellowWithCommentAndNotesSheet() throws Exception {
        String content = "{\"headers\":[\"Item\",\"Amount\",\"Total\"],"
            + "\"rows\":[[\"Widget\",\"100\",\"100\"],[\"Gadget\",\"250\",\"250\"]]}";
        List<ConversionWarning> warnings = List.of(
            new ConversionWarning("B3", "Amount does not match the source."),
            new ConversionWarning("", "General note"));

        BuiltConversion built = builder.build("invoice.pdf", "xlsx", content,
            "Widget 100 Gadget 250", true, warnings, 5);

        assertEquals("invoice.xlsx", built.outputFilename());
        assertEquals(AiOutputBuilder.XLSX_CONTENT_TYPE, built.contentType());
        assertEquals(6, built.verifiedCellCount());
        assertEquals(2, built.warnings().size());

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(built.bytes()))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            XSSFCell header = sheet.getRow(0).getCell(0);
            assertEquals("Item", header.getStringCellValue());
            assertFalse(header.getCellStyle().getFillPattern() == FillPatternType.SOLID_FOREGROUND
                && header.getCellStyle().getFillForegroundColorColor() != null);

            XSSFCell warned = sheet.getRow(2).getCell(1); // B3
            assertEquals(CellType.NUMERIC, warned.getCellType());
            assertEquals(250.0, warned.getNumericCellValue(), 0.0001);
            XSSFCellStyle style = warned.getCellStyle();
            assertEquals(FillPatternType.SOLID_FOREGROUND, style.getFillPattern());
            assertNotNull(style.getFillForegroundColorColor());
            assertEquals("FEF08A", style.getFillForegroundColorColor().getARGBHex().substring(2).toUpperCase());

            Comment comment = warned.getCellComment();
            assertNotNull(comment, "Warned cell must have a comment");
            assertTrue(comment.getString().getString().contains("Amount does not match"));

            XSSFCell clean = sheet.getRow(1).getCell(0); // A2
            assertFalse(clean.getCellStyle().getFillPattern() == FillPatternType.SOLID_FOREGROUND
                && clean.getCellStyle().getFillForegroundColorColor() != null);

            XSSFSheet notes = workbook.getSheet("Kontrol Notları");
            assertNotNull(notes, "Expected Kontrol Notları worksheet");
            assertEquals("Hücre", notes.getRow(0).getCell(0).getStringCellValue());
            assertEquals("Sheet1!B3", notes.getRow(1).getCell(0).getStringCellValue());
            assertEquals("Amount does not match the source.", notes.getRow(1).getCell(1).getStringCellValue());
            assertEquals("Genel", notes.getRow(2).getCell(0).getStringCellValue());
            assertEquals("General note", notes.getRow(2).getCell(1).getStringCellValue());
        }
    }

    @Test
    void xlsxCrossCheckFlagsMissingNumberAndWrongTotal() throws Exception {
        String content = "{\"headers\":[\"Item\",\"Amount\"],"
            + "\"rows\":[[\"Widget\",\"100\"],[\"Gadget\",\"200\"],[\"Toplam\",\"350\"]]}";

        BuiltConversion built = builder.build("report.pdf", "xlsx", content,
            "Widget 100 Gadget 200 Shipping 45", true, List.of(), 0);

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(built.bytes()))) {
            XSSFSheet notes = workbook.getSheet("Kontrol Notları");
            assertNotNull(notes);
            int rowCount = notes.getLastRowNum();
            assertTrue(rowCount >= 2, "Expected cross-check notes, got " + rowCount);
        }
        assertTrue(built.warnings().stream().anyMatch(w -> "B4".equals(w.cell())));
        assertTrue(built.warnings().stream().anyMatch(w -> w.message().contains("45")));
    }

    @Test
    void xlsxAcceptsDelimitedTextFallback() throws Exception {
        BuiltConversion built = builder.build("data.pdf", "xlsx", "Item;Amount\nA;10\nB;20",
            null, false, List.of(), 0);

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(built.bytes()))) {
            XSSFSheet sheet = workbook.getSheetAt(0);
            assertEquals("Item", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("Amount", sheet.getRow(0).getCell(1).getStringCellValue());
            assertEquals("A", sheet.getRow(1).getCell(0).getStringCellValue());
            assertEquals(CellType.NUMERIC, sheet.getRow(2).getCell(1).getCellType());
            assertEquals(20.0, sheet.getRow(2).getCell(1).getNumericCellValue(), 0.0001);
        }
    }

    @Test
    void xlsxWritesNumericCellsForTrUsAndCurrencyAmountsButKeepsCodesAsText() throws Exception {
        String content = "{\"headers\":[\"Kalem\",\"Tutar\",\"Kod\",\"Tarih\",\"Telefon\",\"IBAN\"],"
            + "\"rows\":["
            + "[\"Web Tasarım\",\"12.500,00\",\"QA-2026-001\",\"17.12.2026\",\"05551234567\",\"TR330006100519786457841326\"],"
            + "[\"Sunucu\",\"12,500.00\",\"00123\",\"2026-12-17\",\"+90 555 123 45 67\",\"\"],"
            + "[\"Danışmanlık\",\"$1,250.00\",\"INV-2026-04\",\"17/12/2026\",\"\",\"\"],"
            + "[\"Adet\",\"12500\",\"\",\"\",\"\",\"\"],"
            + "[\"Para Birimi\",\"20.000,00 TL\",\"\",\"\",\"\",\"\"],"
            + "[\"İndirim\",\"4.250,50\",\"\",\"\",\"\",\"\"]"
            + "]}";

        BuiltConversion built = builder.build("invoice.pdf", "xlsx", content,
            null, false, List.of(), 0);

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(built.bytes()))) {
            XSSFSheet sheet = workbook.getSheetAt(0);

            XSSFCell trAmount = sheet.getRow(1).getCell(1);
            assertEquals(CellType.NUMERIC, trAmount.getCellType());
            assertEquals(12500.0, trAmount.getNumericCellValue(), 0.0001);
            assertEquals("#,##0.00", trAmount.getCellStyle().getDataFormatString());

            XSSFCell usAmount = sheet.getRow(2).getCell(1);
            assertEquals(CellType.NUMERIC, usAmount.getCellType());
            assertEquals(12500.0, usAmount.getNumericCellValue(), 0.0001);
            assertEquals("#,##0.00", usAmount.getCellStyle().getDataFormatString());

            XSSFCell usdAmount = sheet.getRow(3).getCell(1);
            assertEquals(CellType.NUMERIC, usdAmount.getCellType());
            assertEquals(1250.0, usdAmount.getNumericCellValue(), 0.0001);
            assertTrue(usdAmount.getCellStyle().getDataFormatString().contains("#,##0.00"),
                "Currency format expected, got " + usdAmount.getCellStyle().getDataFormatString());

            XSSFCell integerAmount = sheet.getRow(4).getCell(1);
            assertEquals(CellType.NUMERIC, integerAmount.getCellType());
            assertEquals(12500.0, integerAmount.getNumericCellValue(), 0.0001);
            assertEquals("#,##0", integerAmount.getCellStyle().getDataFormatString());

            XSSFCell tlAmount = sheet.getRow(5).getCell(1);
            assertEquals(CellType.NUMERIC, tlAmount.getCellType());
            assertEquals(20000.0, tlAmount.getNumericCellValue(), 0.0001);
            assertTrue(tlAmount.getCellStyle().getDataFormatString().contains("#,##0.00\" TL\""),
                "TL suffix format expected, got " + tlAmount.getCellStyle().getDataFormatString());

            XSSFCell discount = sheet.getRow(6).getCell(1);
            assertEquals(CellType.NUMERIC, discount.getCellType());
            assertEquals(4250.50, discount.getNumericCellValue(), 0.0001);

            // Reference codes, dates, phones and IBANs must stay text.
            assertEquals(CellType.STRING, sheet.getRow(1).getCell(2).getCellType());
            assertEquals("QA-2026-001", sheet.getRow(1).getCell(2).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(2).getCell(2).getCellType());
            assertEquals("00123", sheet.getRow(2).getCell(2).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(3).getCell(2).getCellType());
            assertEquals("INV-2026-04", sheet.getRow(3).getCell(2).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(1).getCell(3).getCellType());
            assertEquals("17.12.2026", sheet.getRow(1).getCell(3).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(2).getCell(3).getCellType());
            assertEquals("2026-12-17", sheet.getRow(2).getCell(3).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(3).getCell(3).getCellType());
            assertEquals("17/12/2026", sheet.getRow(3).getCell(3).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(1).getCell(4).getCellType());
            assertEquals("05551234567", sheet.getRow(1).getCell(4).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(2).getCell(4).getCellType());
            assertEquals("+90 555 123 45 67", sheet.getRow(2).getCell(4).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(1).getCell(5).getCellType());
            assertEquals("TR330006100519786457841326", sheet.getRow(1).getCell(5).getStringCellValue());
        }
    }

    @Test
    void docxBuildsValidDocumentWithHeadingsAndBullets() throws Exception {
        BuiltConversion built = builder.build("notes.pdf", "docx", "# Title\n\n## Section\n- First\n- Second",
            null, false, List.of(), 0);

        assertEquals("notes.docx", built.outputFilename());
        assertEquals(AiOutputBuilder.DOCX_CONTENT_TYPE, built.contentType());
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(built.bytes()))) {
            List<XWPFParagraph> paragraphs = document.getParagraphs();
            assertTrue(paragraphs.size() >= 5);
            assertEquals("Title", paragraphs.get(0).getText());
            assertTrue(paragraphs.get(0).getRuns().get(0).isBold());
            assertEquals("• First", paragraphs.get(3).getText());
        }
    }

    @Test
    void txtReturnsUtf8Content() {
        BuiltConversion built = builder.build("notes.pdf", "txt", "Merhaba dünya", null, false, List.of(), 0);

        assertEquals("notes.txt", built.outputFilename());
        assertTrue(built.contentType().startsWith("text/plain"));
        assertEquals("Merhaba dünya", new String(built.bytes(), StandardCharsets.UTF_8));
    }

    @Test
    void jsonPrettyPrintsContent() throws Exception {
        BuiltConversion built = builder.build("data.pdf", "json", "{\"a\":1,\"b\":[2,3]}", null, false, List.of(), 0);

        assertEquals("data.json", built.outputFilename());
        assertTrue(built.contentType().startsWith("application/json"));
        var node = objectMapper.readTree(built.bytes());
        assertEquals(1, node.get("a").asInt());
        assertEquals(2, node.get("b").size());
    }

    @Test
    void svgIsAlwaysSanitized() {
        String malicious = "<svg xmlns=\"http://www.w3.org/2000/svg\" onload=\"alert(1)\">"
            + "<script>alert(2)</script><rect width=\"10\" height=\"10\"/></svg>";

        BuiltConversion built = builder.build("logo.pdf", "svg", malicious, null, false, List.of(), 0);

        assertEquals("logo.svg", built.outputFilename());
        assertTrue(built.contentType().startsWith("image/svg+xml"));
        String svg = new String(built.bytes(), StandardCharsets.UTF_8);
        assertFalse(svg.toLowerCase().contains("script"));
        assertFalse(svg.toLowerCase().contains("onload"));
        assertTrue(svg.contains("<rect"));
    }

    @Test
    void invalidSvgIsRejected() {
        try {
            builder.build("logo.pdf", "svg", "<html><body>not svg</body></html>", null, false, List.of(), 0);
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("SVG"));
            return;
        }
        throw new AssertionError("Expected IllegalArgumentException for non-SVG content");
    }
}
