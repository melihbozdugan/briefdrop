package com.example.briefdrop.conversion;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * In-memory deterministic conversion engine (no external services, pure Java).
 *
 * <p>Images: PNG/JPG/WEBP interconversion and single-page PDF wrapping.
 * Tables/data: CSV, XLSX and JSON round-trips with bounded memory and row
 * counts.</p>
 */
@Service
public class DeterministicConversionService {

    public static final long MAX_INPUT_BYTES = 25L * 1024L * 1024L;
    public static final int MAX_ROWS = 50_000;

    private static final byte[] UTF8_BOM = new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};
    private static final float PDF_LONG_SIDE_POINTS = 842f; // A4 long side
    private static final int MAX_COLUMN_WIDTH = 255 * 256;

    private final ObjectMapper objectMapper;

    public DeterministicConversionService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * Converts the given input bytes to the requested target format.
     *
     * @throws ConversionTooLargeException when the input exceeds {@link #MAX_INPUT_BYTES}
     * @throws IllegalArgumentException    for malformed, empty or unsupported input
     */
    public ConvertedFileResult convert(String originalFilename, byte[] input, String targetFormat) {
        if (input == null || input.length == 0) {
            throw new IllegalArgumentException("The source file is empty.");
        }
        if (input.length > MAX_INPUT_BYTES) {
            throw new ConversionTooLargeException(
                "File is too large to convert. Maximum size is " + (MAX_INPUT_BYTES / (1024 * 1024)) + " MB.");
        }
        String target = normalizeTarget(targetFormat);
        if (target.isEmpty()) {
            throw new IllegalArgumentException("A target format is required.");
        }

        String source = extensionOf(originalFilename);
        byte[] output;
        String contentType;

        switch (source) {
            case "png", "jpg", "jpeg", "webp" -> {
                String imageTarget = "jpeg".equals(target) ? "jpg" : target;
                if (!List.of("jpg", "png", "pdf").contains(imageTarget)) {
                    throw new IllegalArgumentException(
                        "Unsupported conversion: " + source + " -> " + target);
                }
                output = convertImage(source, input, imageTarget);
                contentType = switch (imageTarget) {
                    case "jpg" -> "image/jpeg";
                    case "png" -> "image/png";
                    default -> "application/pdf";
                };
                target = imageTarget;
            }
            case "csv" -> {
                TableData table = parseCsv(input);
                output = switch (target) {
                    case "xlsx" -> writeXlsx(table);
                    case "json" -> writeJson(table);
                    default -> throw unsupported(source, target);
                };
                contentType = switch (target) {
                    case "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                    default -> "application/json;charset=UTF-8";
                };
            }
            case "xlsx" -> {
                TableData table = parseXlsx(input);
                output = switch (target) {
                    case "csv" -> writeCsv(table);
                    case "json" -> writeJson(table);
                    default -> throw unsupported(source, target);
                };
                contentType = switch (target) {
                    case "csv" -> "text/csv;charset=UTF-8";
                    default -> "application/json;charset=UTF-8";
                };
            }
            case "json" -> {
                TableData table = parseJson(input);
                output = switch (target) {
                    case "csv" -> writeCsv(table);
                    case "xlsx" -> writeXlsx(table);
                    default -> throw unsupported(source, target);
                };
                contentType = switch (target) {
                    case "csv" -> "text/csv;charset=UTF-8";
                    default -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
                };
            }
            default -> throw unsupported(source, target);
        }

        return new ConvertedFileResult(output, outputFilename(originalFilename, target), contentType);
    }

    private IllegalArgumentException unsupported(String source, String target) {
        return new IllegalArgumentException(
            "Unsupported conversion: " + (source.isEmpty() ? "(unknown)" : source) + " -> " + target);
    }

    // ---------------------------------------------------------------------
    // Images
    // ---------------------------------------------------------------------

    private byte[] convertImage(String source, byte[] input, String target) {
        BufferedImage image = readImage(input);
        return switch (target) {
            case "jpg" -> writeJpg(image);
            case "png" -> writePng(image);
            case "pdf" -> writeImagePdf(source, image);
            default -> throw new IllegalArgumentException("Unsupported image target: " + target);
        };
    }

    private BufferedImage readImage(byte[] input) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(input));
            if (image == null || image.getWidth() <= 0 || image.getHeight() <= 0) {
                throw new IllegalArgumentException("The file is not a valid or supported image.");
            }
            return image;
        } catch (IOException e) {
            throw new IllegalArgumentException("The file is not a valid or supported image.", e);
        }
    }

    /** Flattens alpha onto a white background and encodes as RGB JPEG. */
    private byte[] writeJpg(BufferedImage source) {
        BufferedImage rgb = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = rgb.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
            graphics.drawImage(source, 0, 0, null);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(rgb, "jpg", out)) {
                throw new IllegalArgumentException("No JPEG writer is available.");
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not encode the image as JPEG.", e);
        }
        return out.toByteArray();
    }

    private byte[] writePng(BufferedImage source) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(source, "png", out)) {
                throw new IllegalArgumentException("No PNG writer is available.");
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not encode the image as PNG.", e);
        }
        return out.toByteArray();
    }

    /** Wraps the image in a single-page PDF, keeping the aspect ratio. */
    private byte[] writeImagePdf(String source, BufferedImage image) {
        try (PDDocument document = new PDDocument()) {
            float maxSide = Math.max(image.getWidth(), image.getHeight());
            float scale = PDF_LONG_SIDE_POINTS / maxSide;
            float width = Math.max(1f, image.getWidth() * scale);
            float height = Math.max(1f, image.getHeight() * scale);

            PDPage page = new PDPage(new PDRectangle(width, height));
            document.addPage(page);

            PDImageXObject pdImage = ("jpg".equals(source) || "jpeg".equals(source))
                ? JPEGFactory.createFromImage(document, image)
                : LosslessFactory.createFromImage(document, image);

            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(pdImage, 0, 0, width, height);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not build the PDF document.", e);
        }
    }

    // ---------------------------------------------------------------------
    // Tables: CSV <-> XLSX <-> JSON
    // ---------------------------------------------------------------------

    private record TableData(List<String> headers, List<List<String>> rows) {
    }

    private TableData parseCsv(byte[] input) {
        String text = stripBom(new String(input, StandardCharsets.UTF_8));
        if (text.isBlank()) {
            throw new IllegalArgumentException("The CSV file is empty.");
        }
        char delimiter = detectDelimiter(text);
        CSVFormat format = CSVFormat.DEFAULT.builder()
            .setDelimiter(delimiter)
            .setHeader()
            .setSkipHeaderRecord(true)
            .setIgnoreEmptyLines(true)
            .build();

        try (CSVParser parser = CSVParser.parse(new StringReader(text), format)) {
            List<String> headers = new ArrayList<>(parser.getHeaderNames());
            if (headers.isEmpty()) {
                throw new IllegalArgumentException("The CSV file has no header row.");
            }
            List<List<String>> rows = new ArrayList<>();
            for (CSVRecord record : parser) {
                if (rows.size() >= MAX_ROWS) {
                    throw new IllegalArgumentException(
                        "The file has more than " + MAX_ROWS + " rows and cannot be converted.");
                }
                List<String> row = new ArrayList<>(headers.size());
                for (int i = 0; i < headers.size(); i++) {
                    row.add(record.size() > i ? record.get(i) : "");
                }
                rows.add(row);
            }
            return new TableData(headers, rows);
        } catch (IOException | RuntimeException e) {
            if (e instanceof IllegalArgumentException iae) {
                throw iae;
            }
            throw new IllegalArgumentException("The file is not a valid CSV document.", e);
        }
    }

    /** Detects comma vs semicolon from the first non-empty line outside quotes. */
    private char detectDelimiter(String text) {
        String[] lines = text.split("\\r?\\n");
        String firstLine = "";
        for (String line : lines) {
            if (!line.isBlank()) {
                firstLine = line;
                break;
            }
        }
        int commas = 0;
        int semicolons = 0;
        boolean inQuotes = false;
        for (int i = 0; i < firstLine.length(); i++) {
            char c = firstLine.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (!inQuotes) {
                if (c == ',') {
                    commas++;
                } else if (c == ';') {
                    semicolons++;
                }
            }
        }
        return semicolons > commas ? ';' : ',';
    }

    private TableData parseXlsx(byte[] input) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(input))) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new IllegalArgumentException("The workbook has no sheets.");
            }
            Sheet sheet = workbook.getSheetAt(0);
            if (sheet.getPhysicalNumberOfRows() == 0) {
                throw new IllegalArgumentException("The first worksheet is empty.");
            }
            DataFormatter formatter = new DataFormatter(Locale.ROOT);

            int firstRowNum = sheet.getFirstRowNum();
            Row headerRow = sheet.getRow(firstRowNum);
            if (headerRow == null) {
                throw new IllegalArgumentException("The first worksheet has no header row.");
            }
            int headerCells = headerRow.getLastCellNum();
            int columnCount = Math.max(0, headerCells);
            int lastRowNum = sheet.getLastRowNum();
            for (int r = firstRowNum; r <= lastRowNum && r <= firstRowNum + MAX_ROWS + 1; r++) {
                Row row = sheet.getRow(r);
                if (row != null && row.getLastCellNum() > columnCount) {
                    columnCount = row.getLastCellNum();
                }
            }
            if (columnCount <= 0) {
                throw new IllegalArgumentException("The first worksheet has no columns.");
            }

            List<String> headers = new ArrayList<>(columnCount);
            for (int c = 0; c < columnCount; c++) {
                headers.add(formatted(headerRow, c, formatter).trim());
            }

            List<List<String>> rows = new ArrayList<>();
            for (int r = firstRowNum + 1; r <= lastRowNum; r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                List<String> values = new ArrayList<>(columnCount);
                boolean hasValue = false;
                for (int c = 0; c < columnCount; c++) {
                    String value = formatted(row, c, formatter);
                    if (!value.isBlank()) {
                        hasValue = true;
                    }
                    values.add(value);
                }
                if (!hasValue) {
                    continue;
                }
                if (rows.size() >= MAX_ROWS) {
                    throw new IllegalArgumentException(
                        "The file has more than " + MAX_ROWS + " rows and cannot be converted.");
                }
                rows.add(values);
            }
            return new TableData(headers, rows);
        } catch (IOException | RuntimeException e) {
            if (e instanceof IllegalArgumentException iae) {
                throw iae;
            }
            throw new IllegalArgumentException("The file is not a valid XLSX workbook.", e);
        }
    }

    private String formatted(Row row, int column, DataFormatter formatter) {
        Cell cell = row.getCell(column, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
        if (cell == null) {
            return "";
        }
        return formatter.formatCellValue(cell);
    }

    private TableData parseJson(byte[] input) {
        JsonNode root;
        try {
            root = objectMapper.readTree(input);
        } catch (IOException e) {
            throw new IllegalArgumentException("The file is not a valid JSON document.", e);
        }
        if (root == null || root.isMissingNode() || root.isNull()) {
            throw new IllegalArgumentException("The JSON document is empty.");
        }

        List<String> headers = new ArrayList<>();
        Set<String> headerSet = new LinkedHashSet<>();
        List<JsonNode> nodes = new ArrayList<>();

        if (root.isArray()) {
            ArrayNode array = (ArrayNode) root;
            for (JsonNode element : array) {
                if (nodes.size() >= MAX_ROWS) {
                    throw new IllegalArgumentException(
                        "The file has more than " + MAX_ROWS + " rows and cannot be converted.");
                }
                nodes.add(element);
                if (element instanceof ObjectNode obj) {
                    obj.fieldNames().forEachRemaining(name -> {
                        if (headerSet.add(name)) {
                            headers.add(name);
                        }
                    });
                } else {
                    if (headerSet.add("value")) {
                        headers.add("value");
                    }
                }
            }
        } else if (root.isObject()) {
            ObjectNode obj = (ObjectNode) root;
            obj.fieldNames().forEachRemaining(name -> {
                if (headerSet.add(name)) {
                    headers.add(name);
                }
            });
            nodes.add(obj);
        } else {
            throw new IllegalArgumentException(
                "Unsupported JSON root: expected an object or an array of objects.");
        }

        if (headers.isEmpty()) {
            throw new IllegalArgumentException("The JSON document has no fields to convert.");
        }

        List<List<String>> rows = new ArrayList<>(nodes.size());
        for (JsonNode node : nodes) {
            List<String> values = new ArrayList<>(headers.size());
            for (String header : headers) {
                if (node instanceof ObjectNode obj) {
                    values.add(jsonValueToString(obj.get(header)));
                } else {
                    values.add("value".equals(header) ? jsonValueToString(node) : "");
                }
            }
            rows.add(values);
        }
        return new TableData(headers, rows);
    }

    private String jsonValueToString(JsonNode value) {
        if (value == null || value.isNull() || value.isMissingNode()) {
            return "";
        }
        if (value.isTextual()) {
            return value.asText();
        }
        if (value.isContainerNode()) {
            try {
                return objectMapper.writeValueAsString(value);
            } catch (JsonProcessingException e) {
                return value.toString();
            }
        }
        return value.asText();
    }

    private byte[] writeCsv(TableData table) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(UTF8_BOM);
        try (Writer writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT)) {
            printer.printRecord(table.headers().stream().map(this::escapeFormula).toList());
            for (List<String> row : table.rows()) {
                printer.printRecord(row.stream().map(this::escapeFormula).toList());
            }
            printer.flush();
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not build the CSV document.", e);
        }
        return out.toByteArray();
    }

    /** Neutralises spreadsheet formula injection in exported CSV cells. */
    private String escapeFormula(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        char first = value.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            return "'" + value;
        }
        return value;
    }

    private byte[] writeJson(TableData table) {
        ArrayNode array = objectMapper.createArrayNode();
        for (List<String> row : table.rows()) {
            ObjectNode node = objectMapper.createObjectNode();
            for (int i = 0; i < table.headers().size(); i++) {
                node.put(table.headers().get(i), i < row.size() ? row.get(i) : "");
            }
            array.add(node);
        }
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(array);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Could not build the JSON document.", e);
        }
    }

    private byte[] writeXlsx(TableData table) {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("Sheet1");

            CellStyle headerStyle = workbook.createCellStyle();
            Font boldFont = workbook.createFont();
            boldFont.setBold(true);
            headerStyle.setFont(boldFont);

            Map<String, CellStyle> numericStyles = new LinkedHashMap<>();

            Row headerRow = sheet.createRow(0);
            int[] maxLengths = new int[table.headers().size()];
            for (int c = 0; c < table.headers().size(); c++) {
                String header = table.headers().get(c);
                Cell cell = headerRow.createCell(c);
                cell.setCellValue(header);
                cell.setCellStyle(headerStyle);
                maxLengths[c] = Math.max(maxLengths[c], header == null ? 0 : header.length());
            }

            for (int r = 0; r < table.rows().size(); r++) {
                Row row = sheet.createRow(r + 1);
                List<String> values = table.rows().get(r);
                for (int c = 0; c < table.headers().size(); c++) {
                    String value = c < values.size() ? values.get(c) : "";
                    Cell cell = row.createCell(c);
                    NumericValueParser.ParsedNumber number = NumericValueParser.parse(value);
                    if (number != null) {
                        cell.setCellValue(number.value().doubleValue());
                        cell.setCellStyle(numericStyles.computeIfAbsent(number.format(), format -> {
                            CellStyle style = workbook.createCellStyle();
                            style.setDataFormat(workbook.createDataFormat().getFormat(format));
                            return style;
                        }));
                    } else {
                        cell.setCellValue(value == null ? "" : value);
                    }
                    if (value != null && c < maxLengths.length) {
                        maxLengths[c] = Math.max(maxLengths[c], value.length());
                    }
                }
            }

            for (int c = 0; c < maxLengths.length; c++) {
                int widthUnits = Math.min(255, Math.max(10, maxLengths[c] + 2));
                sheet.setColumnWidth(c, Math.min(MAX_COLUMN_WIDTH, widthUnits * 256));
            }

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not build the XLSX workbook.", e);
        }
    }

    // ---------------------------------------------------------------------
    // Names and helpers
    // ---------------------------------------------------------------------

    private String normalizeTarget(String targetFormat) {
        if (targetFormat == null) {
            return "";
        }
        String target = targetFormat.trim().toLowerCase(Locale.ROOT);
        return target.startsWith(".") ? target.substring(1) : target;
    }

    private String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        String name = filename.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** Sanitised original base name plus the new extension (for example {@code fiyat-listesi.xlsx}). */
    String outputFilename(String originalFilename, String targetExtension) {
        String name = originalFilename == null ? "" : originalFilename.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        base = base.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        if (base.isBlank()) {
            base = "converted";
        }
        return base + "." + targetExtension;
    }

    private String stripBom(String value) {
        return value.startsWith("\uFEFF") ? value.substring(1) : value;
    }
}
