package com.example.briefdrop.conversion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeterministicConversionServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DeterministicConversionService service = new DeterministicConversionService(objectMapper);

    // ------------------------------------------------------------------
    // Images
    // ------------------------------------------------------------------

    @Test
    void transparentPngToJpgFlattensAlphaOntoWhiteBackground() throws Exception {
        BufferedImage image = new BufferedImage(32, 16, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setColor(new Color(0, 0, 0, 0));
        g.fillRect(0, 0, 32, 16);
        g.setColor(new Color(255, 0, 0, 255));
        g.fillRect(16, 0, 16, 16);
        g.dispose();
        byte[] png = toPng(image);

        ConvertedFileResult result = service.convert("logo.png", png, "jpg");

        assertEquals("logo.jpg", result.outputFilename());
        assertEquals("image/jpeg", result.contentType());
        assertTrue(result.bytes().length > 2
            && (result.bytes()[0] & 0xFF) == 0xFF
            && (result.bytes()[1] & 0xFF) == 0xD8, "JPEG signature expected");

        BufferedImage converted = ImageIO.read(new ByteArrayInputStream(result.bytes()));
        assertNotNull(converted);
        int transparentArea = converted.getRGB(2, 2);
        int r = (transparentArea >> 16) & 0xFF;
        int gr = (transparentArea >> 8) & 0xFF;
        int b = transparentArea & 0xFF;
        assertTrue(r > 235 && gr > 235 && b > 235,
            "Transparent pixels must become white, not black; was rgb(" + r + "," + gr + "," + b + ")");
        int redArea = converted.getRGB(24, 8);
        assertTrue(((redArea >> 16) & 0xFF) > 200 && ((redArea >> 8) & 0xFF) < 60,
            "Opaque red area should stay red");
    }

    @Test
    void jpgToPngProducesValidPng() throws Exception {
        BufferedImage image = new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, 20, 10);
        g.dispose();
        ByteArrayOutputStream jpgOut = new ByteArrayOutputStream();
        ImageIO.write(image, "jpg", jpgOut);

        ConvertedFileResult result = service.convert("photo.jpeg", jpgOut.toByteArray(), "png");

        assertEquals("photo.png", result.outputFilename());
        assertEquals("image/png", result.contentType());
        assertTrue((result.bytes()[0] & 0xFF) == 0x89
            && result.bytes()[1] == 'P' && result.bytes()[2] == 'N' && result.bytes()[3] == 'G',
            "PNG signature expected");
        BufferedImage converted = ImageIO.read(new ByteArrayInputStream(result.bytes()));
        assertNotNull(converted);
        assertEquals(20, converted.getWidth());
        assertEquals(10, converted.getHeight());
    }

    @Test
    void pngToPdfCreatesSinglePagePreservingAspectRatio() throws Exception {
        BufferedImage image = new BufferedImage(400, 200, BufferedImage.TYPE_INT_ARGB);
        byte[] png = toPng(image);

        ConvertedFileResult result = service.convert("diagram.png", png, "pdf");

        assertEquals("diagram.pdf", result.outputFilename());
        assertEquals("application/pdf", result.contentType());
        assertEquals("%PDF", new String(result.bytes(), 0, 4, StandardCharsets.US_ASCII));

        try (PDDocument document = Loader.loadPDF(result.bytes())) {
            assertEquals(1, document.getNumberOfPages());
            var box = document.getPage(0).getMediaBox();
            assertEquals(2.0f, box.getWidth() / box.getHeight(), 0.02f);
        }
    }

    // ------------------------------------------------------------------
    // CSV <-> XLSX
    // ------------------------------------------------------------------

    @Test
    void commaCsvToXlsxAndBackPreservesData() throws Exception {
        String csv = "name,amount\nAlice,10\nBob,20\n";

        ConvertedFileResult xlsx = service.convert(
            "fiyat-listesi.csv", csv.getBytes(StandardCharsets.UTF_8), "xlsx");

        assertEquals("fiyat-listesi.xlsx", xlsx.outputFilename());
        assertEquals("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", xlsx.contentType());

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsx.bytes()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals("name", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("amount", sheet.getRow(0).getCell(1).getStringCellValue());
            assertTrue(workbook.getFontAt(sheet.getRow(0).getCell(0).getCellStyle().getFontIndex()).getBold(),
                "Header row must be bold");
            assertEquals("Alice", sheet.getRow(1).getCell(0).getStringCellValue());
            assertEquals(CellType.NUMERIC, sheet.getRow(1).getCell(1).getCellType());
            assertEquals(10.0, sheet.getRow(1).getCell(1).getNumericCellValue(), 0.0001);
            assertEquals("Bob", sheet.getRow(2).getCell(0).getStringCellValue());
            assertEquals(CellType.NUMERIC, sheet.getRow(2).getCell(1).getCellType());
            assertEquals(20.0, sheet.getRow(2).getCell(1).getNumericCellValue(), 0.0001);
        }

        ConvertedFileResult csvBack = service.convert(xlsx.outputFilename(), xlsx.bytes(), "csv");
        assertEquals("fiyat-listesi.csv", csvBack.outputFilename());
        List<CSVRecord> records = parseCsvRecords(csvBack.bytes());
        assertEquals(3, records.size());
        assertEquals(List.of("name", "amount"), records.get(0).toList());
        assertEquals(List.of("Alice", "10"), records.get(1).toList());
        assertEquals(List.of("Bob", "20"), records.get(2).toList());
    }

    @Test
    void csvToXlsxWritesNumericCellsAndKeepsPhoneDateCodesAsText() throws Exception {
        String csv = "name,amount,date,phone,code\n"
            + "Alice,\"12.500,00\",17.12.2026,05551234567,00123\n"
            + "Bob,\"12,500.50\",2026-12-17,+90 555 123 45 67,QA-2026-001\n"
            + "Cem,\"20.000,00 TL\",17/12/2026,,INV-2026-04\n"
            + "Deniz,12500,,\"\",\n";

        ConvertedFileResult xlsx = service.convert("prices.csv", csv.getBytes(StandardCharsets.UTF_8), "xlsx");

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsx.bytes()))) {
            XSSFSheet sheet = workbook.getSheetAt(0);

            assertEquals(CellType.NUMERIC, sheet.getRow(1).getCell(1).getCellType());
            assertEquals(12500.0, sheet.getRow(1).getCell(1).getNumericCellValue(), 0.0001);
            assertEquals("#,##0.00", sheet.getRow(1).getCell(1).getCellStyle().getDataFormatString());

            assertEquals(CellType.NUMERIC, sheet.getRow(2).getCell(1).getCellType());
            assertEquals(12500.50, sheet.getRow(2).getCell(1).getNumericCellValue(), 0.0001);

            assertEquals(CellType.NUMERIC, sheet.getRow(3).getCell(1).getCellType());
            assertEquals(20000.0, sheet.getRow(3).getCell(1).getNumericCellValue(), 0.0001);
            assertTrue(sheet.getRow(3).getCell(1).getCellStyle().getDataFormatString().contains("#,##0.00\" TL\""),
                "TL format expected");

            assertEquals(CellType.NUMERIC, sheet.getRow(4).getCell(1).getCellType());
            assertEquals(12500.0, sheet.getRow(4).getCell(1).getNumericCellValue(), 0.0001);
            assertEquals("#,##0", sheet.getRow(4).getCell(1).getCellStyle().getDataFormatString());

            assertEquals(CellType.STRING, sheet.getRow(1).getCell(2).getCellType());
            assertEquals("17.12.2026", sheet.getRow(1).getCell(2).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(2).getCell(2).getCellType());
            assertEquals("2026-12-17", sheet.getRow(2).getCell(2).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(3).getCell(2).getCellType());
            assertEquals("17/12/2026", sheet.getRow(3).getCell(2).getStringCellValue());

            assertEquals(CellType.STRING, sheet.getRow(1).getCell(3).getCellType());
            assertEquals("05551234567", sheet.getRow(1).getCell(3).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(2).getCell(3).getCellType());
            assertEquals("+90 555 123 45 67", sheet.getRow(2).getCell(3).getStringCellValue());

            assertEquals(CellType.STRING, sheet.getRow(1).getCell(4).getCellType());
            assertEquals("00123", sheet.getRow(1).getCell(4).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(2).getCell(4).getCellType());
            assertEquals("QA-2026-001", sheet.getRow(2).getCell(4).getStringCellValue());
            assertEquals(CellType.STRING, sheet.getRow(3).getCell(4).getCellType());
            assertEquals("INV-2026-04", sheet.getRow(3).getCell(4).getStringCellValue());
        }
    }

    @Test
    void semicolonCsvAutoDetectionRoundTripsThroughXlsx() throws Exception {
        String csv = "name;city\nAli;Istanbul\nVeli;Ankara\n";

        ConvertedFileResult xlsx = service.convert("cities.csv", csv.getBytes(StandardCharsets.UTF_8), "xlsx");
        ConvertedFileResult csvBack = service.convert(xlsx.outputFilename(), xlsx.bytes(), "csv");

        List<CSVRecord> records = parseCsvRecords(csvBack.bytes());
        assertEquals(3, records.size());
        assertEquals(List.of("name", "city"), records.get(0).toList());
        assertEquals(List.of("Ali", "Istanbul"), records.get(1).toList());
        assertEquals(List.of("Veli", "Ankara"), records.get(2).toList());
    }

    // ------------------------------------------------------------------
    // JSON conversions
    // ------------------------------------------------------------------

    @Test
    void jsonArrayToXlsxToJsonAndToCsv() throws Exception {
        String json = "[{\"name\":\"Alice\",\"tags\":[\"a\",\"b\"],\"meta\":{\"x\":1}},"
            + "{\"name\":\"Bob\",\"city\":\"Paris\"}]";

        ConvertedFileResult xlsx = service.convert("data.json", json.getBytes(StandardCharsets.UTF_8), "xlsx");
        assertEquals("data.xlsx", xlsx.outputFilename());
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(xlsx.bytes()))) {
            Sheet sheet = workbook.getSheetAt(0);
            assertEquals("name", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("tags", sheet.getRow(0).getCell(1).getStringCellValue());
            assertEquals("meta", sheet.getRow(0).getCell(2).getStringCellValue());
            assertEquals("city", sheet.getRow(0).getCell(3).getStringCellValue());
            assertEquals("Alice", sheet.getRow(1).getCell(0).getStringCellValue());
            assertEquals("[\"a\",\"b\"]", sheet.getRow(1).getCell(1).getStringCellValue());
            assertEquals("{\"x\":1}", sheet.getRow(1).getCell(2).getStringCellValue());
            assertEquals("Bob", sheet.getRow(2).getCell(0).getStringCellValue());
            assertEquals("Paris", sheet.getRow(2).getCell(3).getStringCellValue());
        }

        ConvertedFileResult csv = service.convert("data.json", json.getBytes(StandardCharsets.UTF_8), "csv");
        List<CSVRecord> records = parseCsvRecords(csv.bytes());
        assertEquals(3, records.size());
        assertEquals(List.of("name", "tags", "meta", "city"), records.get(0).toList());
        assertEquals(List.of("Alice", "[\"a\",\"b\"]", "{\"x\":1}", ""), records.get(1).toList());
        assertEquals(List.of("Bob", "", "", "Paris"), records.get(2).toList());

        ConvertedFileResult jsonBack = service.convert("data.xlsx", xlsx.bytes(), "json");
        JsonNode parsed = objectMapper.readTree(jsonBack.bytes());
        assertTrue(parsed.isArray());
        assertEquals(2, parsed.size());
        assertEquals("Alice", parsed.get(0).get("name").asText());
        assertEquals("Paris", parsed.get(1).get("city").asText());
    }

    @Test
    void singleJsonObjectBecomesOneRowTable() throws Exception {
        String json = "{\"id\":7,\"title\":\"Report\"}";

        ConvertedFileResult csv = service.convert("item.json", json.getBytes(StandardCharsets.UTF_8), "csv");
        List<CSVRecord> records = parseCsvRecords(csv.bytes());
        assertEquals(2, records.size());
        assertEquals(List.of("id", "title"), records.get(0).toList());
        assertEquals(List.of("7", "Report"), records.get(1).toList());
    }

    @Test
    void csvToJsonProducesPrettyPrintedArray() throws Exception {
        String csv = "name,role\nAlice,Designer\nBob,Developer\n";

        ConvertedFileResult result = service.convert("team.csv", csv.getBytes(StandardCharsets.UTF_8), "json");

        assertEquals("team.json", result.outputFilename());
        assertEquals("application/json;charset=UTF-8", result.contentType());
        String text = new String(result.bytes(), StandardCharsets.UTF_8);
        assertTrue(text.contains("\n"), "JSON should be pretty-printed");
        JsonNode parsed = objectMapper.readTree(result.bytes());
        assertTrue(parsed.isArray());
        assertEquals(2, parsed.size());
        assertEquals("Designer", parsed.get(0).get("role").asText());
        assertEquals("Bob", parsed.get(1).get("name").asText());
    }

    // ------------------------------------------------------------------
    // Errors and limits
    // ------------------------------------------------------------------

    @Test
    void corruptImageAndUnsupportedConversionAreRejected() {
        assertThrows(IllegalArgumentException.class,
            () -> service.convert("broken.png", "not an image".getBytes(StandardCharsets.UTF_8), "jpg"));
        assertThrows(IllegalArgumentException.class,
            () -> service.convert("notes.txt", "hello".getBytes(StandardCharsets.UTF_8), "pdf"));
        assertThrows(IllegalArgumentException.class,
            () -> service.convert("data.csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8), "pdf"));
    }

    @Test
    void malformedJsonAndUnsupportedRootAreRejected() {
        assertThrows(IllegalArgumentException.class,
            () -> service.convert("bad.json", "{not json".getBytes(StandardCharsets.UTF_8), "csv"));
        assertThrows(IllegalArgumentException.class,
            () -> service.convert("root.json", "42".getBytes(StandardCharsets.UTF_8), "csv"));
        assertThrows(IllegalArgumentException.class,
            () -> service.convert("root.json", "\"just a string\"".getBytes(StandardCharsets.UTF_8), "xlsx"));
    }

    @Test
    void corruptXlsxIsRejected() {
        assertThrows(IllegalArgumentException.class,
            () -> service.convert("broken.xlsx", "not a workbook".getBytes(StandardCharsets.UTF_8), "csv"));
    }

    @Test
    void inputOver25MbIsRejectedWithLimitException() {
        byte[] oversized = new byte[(int) DeterministicConversionService.MAX_INPUT_BYTES + 1];
        assertThrows(ConversionTooLargeException.class,
            () -> service.convert("big.png", oversized, "jpg"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private byte[] toPng(BufferedImage image) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private List<CSVRecord> parseCsvRecords(byte[] bytes) throws Exception {
        String text = new String(bytes, StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        assertFalse(text.isEmpty());
        try (CSVParser parser = CSVParser.parse(new StringReader(text), CSVFormat.DEFAULT)) {
            return new ArrayList<>(parser.getRecords());
        }
    }
}
