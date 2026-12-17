package com.example.briefdrop.conversion;

import com.example.briefdrop.service.SvgSanitizer;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.Comment;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Drawing;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns AI conversion content into real output files.
 *
 * <p>XLSX output marks every warned cell with a yellow {@code #FEF08A} fill, a
 * cell comment and a trailing "Kontrol Notları" worksheet. SVG output is always
 * passed through {@link SvgSanitizer}.</p>
 */
@Component
public class AiOutputBuilder {

    public static final String XLSX_CONTENT_TYPE =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    public static final String DOCX_CONTENT_TYPE =
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final String NOTES_SHEET_NAME = "Kontrol Notları";
    private static final byte[] WARNING_RGB = new byte[]{(byte) 0xFE, (byte) 0xF0, (byte) 0x8A};
    private static final Pattern CELL_REF = Pattern.compile("^([A-Za-z]+)(\\d+)$");
    private static final int MAX_COLUMN_WIDTH = 255 * 256;

    private final ObjectMapper objectMapper;
    private final SvgSanitizer svgSanitizer;
    private final ConversionValidator validator;

    public AiOutputBuilder(ObjectMapper objectMapper,
                           SvgSanitizer svgSanitizer,
                           ConversionValidator validator) {
        this.objectMapper = objectMapper;
        this.svgSanitizer = svgSanitizer;
        this.validator = validator;
    }

    public BuiltConversion build(String originalFilename, String targetFormat, String aiContent,
                                 String sourceText, boolean digitalPdf,
                                 List<ConversionWarning> aiWarnings, int aiVerifiedCellCount) {
        String target = targetFormat == null ? "" : targetFormat.trim().toLowerCase(Locale.ROOT);
        if (target.startsWith(".")) {
            target = target.substring(1);
        }
        return switch (target) {
            case "xlsx" -> buildXlsx(originalFilename, target, aiContent, sourceText, digitalPdf, aiWarnings);
            case "docx" -> buildDocx(originalFilename, target, aiContent, aiWarnings, aiVerifiedCellCount);
            case "txt" -> buildTxt(originalFilename, target, aiContent, aiWarnings, aiVerifiedCellCount);
            case "json" -> buildJson(originalFilename, target, aiContent, aiWarnings, aiVerifiedCellCount);
            case "svg" -> buildSvg(originalFilename, target, aiContent, aiWarnings, aiVerifiedCellCount);
            default -> throw new IllegalArgumentException("Unsupported AI target format: " + target);
        };
    }

    // ---------------------------------------------------------------------
    // XLSX
    // ---------------------------------------------------------------------

    private BuiltConversion buildXlsx(String originalFilename, String target, String aiContent,
                                      String sourceText, boolean digitalPdf, List<ConversionWarning> aiWarnings) {
        ConversionTable parsed = parseTable(aiContent);
        ValidationResult validation = validator.validateTable(parsed, sourceText, digitalPdf, aiWarnings);
        ConversionTable table = validation.table();
        List<ConversionWarning> warnings = validation.warnings();

        int columnCount = Math.max(1, table.columnCount());
        List<String> headers = new ArrayList<>(table.headers());
        while (headers.size() < columnCount) {
            headers.add("Column " + (headers.size() + 1));
        }

        Map<String, List<String>> warningsByCell = new LinkedHashMap<>();
        for (ConversionWarning warning : warnings) {
            if (warning.cell().isBlank()) {
                continue;
            }
            warningsByCell.computeIfAbsent(warning.cell().toUpperCase(Locale.ROOT), key -> new ArrayList<>())
                .add(warning.message());
        }

        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet sheet = workbook.createSheet("Sheet1");
            CreationHelper helper = workbook.getCreationHelper();
            Drawing<?> drawing = sheet.createDrawingPatriarch();

            CellStyle headerStyle = workbook.createCellStyle();
            Font boldFont = workbook.createFont();
            boldFont.setBold(true);
            headerStyle.setFont(boldFont);

            Map<String, CellStyle> numericStyles = new LinkedHashMap<>();
            Map<String, CellStyle> warningStyles = new LinkedHashMap<>();

            Row headerRow = sheet.createRow(0);
            int[] maxLengths = new int[columnCount];
            for (int c = 0; c < columnCount; c++) {
                String header = headers.get(c);
                Cell cell = headerRow.createCell(c);
                cell.setCellValue(header);
                cell.setCellStyle(headerStyle);
                maxLengths[c] = Math.max(maxLengths[c], header.length());
            }

            for (int r = 0; r < table.rows().size(); r++) {
                Row row = sheet.createRow(r + 1);
                List<String> values = table.rows().get(r);
                for (int c = 0; c < columnCount; c++) {
                    String value = c < values.size() ? values.get(c) : "";
                    Cell cell = row.createCell(c);
                    NumericValueParser.ParsedNumber number = NumericValueParser.parse(value);
                    String numberFormat = null;
                    if (number != null) {
                        cell.setCellValue(number.value().doubleValue());
                        numberFormat = number.format();
                        cell.setCellStyle(numericStyle(workbook, numericStyles, numberFormat));
                    } else {
                        cell.setCellValue(value);
                    }
                    maxLengths[c] = Math.max(maxLengths[c], value.length());

                    String ref = validator.cellRef(r, c);
                    List<String> cellWarnings = warningsByCell.get(ref.toUpperCase(Locale.ROOT));
                    if (cellWarnings != null && !cellWarnings.isEmpty()) {
                        cell.setCellStyle(warningStyle(workbook, warningStyles, numberFormat));
                        ClientAnchor anchor = helper.createClientAnchor();
                        anchor.setCol1(c);
                        anchor.setCol2(Math.min(columnCount + 2, c + 3));
                        anchor.setRow1(r + 1);
                        anchor.setRow2(r + 4);
                        Comment comment = drawing.createCellComment(anchor);
                        comment.setAuthor("BriefDrop");
                        comment.setString(helper.createRichTextString(String.join("\n", cellWarnings)));
                        cell.setCellComment(comment);
                    }
                }
            }

            for (int c = 0; c < maxLengths.length; c++) {
                int widthUnits = Math.min(255, Math.max(10, maxLengths[c] + 2));
                sheet.setColumnWidth(c, Math.min(MAX_COLUMN_WIDTH, widthUnits * 256));
            }

            writeNotesSheet(workbook, warnings);

            workbook.write(out);
            return new BuiltConversion(out.toByteArray(),
                outputFilename(originalFilename, target),
                XLSX_CONTENT_TYPE,
                warnings,
                validation.verifiedCellCount());
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not build the XLSX workbook.", e);
        }
    }

    private CellStyle numericStyle(XSSFWorkbook workbook, Map<String, CellStyle> cache, String format) {
        return cache.computeIfAbsent(format, key -> {
            CellStyle style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat(key));
            return style;
        });
    }

    private CellStyle warningStyle(XSSFWorkbook workbook, Map<String, CellStyle> cache, String numberFormat) {
        String key = numberFormat == null ? "" : numberFormat;
        return cache.computeIfAbsent(key, ignored -> {
            XSSFCellStyle style = workbook.createCellStyle();
            if (numberFormat != null) {
                style.setDataFormat(workbook.createDataFormat().getFormat(numberFormat));
            }
            XSSFColor yellow = new XSSFColor(WARNING_RGB, null);
            style.setFillForegroundColor(yellow);
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            return style;
        });
    }

    private void writeNotesSheet(XSSFWorkbook workbook, List<ConversionWarning> warnings) {
        XSSFSheet notes = workbook.createSheet(NOTES_SHEET_NAME);
        CellStyle headerStyle = workbook.createCellStyle();
        Font boldFont = workbook.createFont();
        boldFont.setBold(true);
        headerStyle.setFont(boldFont);

        Row header = notes.createRow(0);
        Cell cellHeader = header.createCell(0);
        cellHeader.setCellValue("Hücre");
        cellHeader.setCellStyle(headerStyle);
        Cell messageHeader = header.createCell(1);
        messageHeader.setCellValue("Kontrol Notu");
        messageHeader.setCellStyle(headerStyle);

        int rowIndex = 1;
        for (ConversionWarning warning : warnings) {
            Row row = notes.createRow(rowIndex++);
            row.createCell(0).setCellValue(notesCellReference(warning.cell()));
            row.createCell(1).setCellValue(warning.message());
        }
        notes.setColumnWidth(0, 14 * 256);
        notes.setColumnWidth(1, 90 * 256);
    }

    private String notesCellReference(String cell) {
        if (cell == null || cell.isBlank()) {
            return "Genel";
        }
        String trimmed = cell.trim();
        return trimmed.contains("!") ? trimmed : "Sheet1!" + trimmed;
    }

    /** Parses AI table content from JSON (headers/rows, array of rows/objects) or delimited text. */
    ConversionTable parseTable(String rawContent) {
        String content = stripOuterFence(rawContent == null ? "" : rawContent).trim();
        if (content.isEmpty()) {
            return new ConversionTable(List.of(), List.of());
        }
        if (content.startsWith("{") || content.startsWith("[")) {
            try {
                JsonNode root = objectMapper.readTree(content);
                if (root != null && !root.isMissingNode() && !root.isNull()) {
                    ConversionTable table = tableFromJson(root);
                    if (table != null) {
                        return table;
                    }
                }
            } catch (IOException ignored) {
                // Not valid JSON: fall through to delimited parsing.
            }
        }
        return parseDelimitedTable(content);
    }

    private ConversionTable tableFromJson(JsonNode root) throws JsonProcessingException {
        if (root.isObject()) {
            if (root.has("table") && root.get("table").isObject()) {
                return tableFromJson(root.get("table"));
            }
            JsonNode headersNode = root.path("headers");
            JsonNode rowsNode = root.path("rows");
            if (headersNode.isArray() && rowsNode.isArray()) {
                List<String> headers = new ArrayList<>();
                for (JsonNode header : headersNode) {
                    headers.add(jsonCell(header));
                }
                List<List<String>> rows = new ArrayList<>();
                for (JsonNode rowNode : rowsNode) {
                    List<String> row = new ArrayList<>();
                    if (rowNode.isArray()) {
                        for (JsonNode cell : rowNode) {
                            row.add(jsonCell(cell));
                        }
                    } else if (rowNode.isObject()) {
                        for (int i = 0; i < headers.size(); i++) {
                            row.add(jsonCell(rowNode.get(headers.get(i))));
                        }
                    } else {
                        row.add(jsonCell(rowNode));
                    }
                    rows.add(row);
                }
                return new ConversionTable(headers, rows);
            }
            // A single object becomes a one-row table of its fields.
            List<String> headers = new ArrayList<>();
            List<String> values = new ArrayList<>();
            root.fields().forEachRemaining(entry -> {
                headers.add(entry.getKey());
                values.add(jsonCell(entry.getValue()));
            });
            if (!headers.isEmpty()) {
                return new ConversionTable(headers, List.of(values));
            }
            return null;
        }
        if (root.isArray()) {
            if (root.isEmpty()) {
                return new ConversionTable(List.of(), List.of());
            }
            boolean allArrays = true;
            boolean allObjects = true;
            for (JsonNode node : root) {
                if (!node.isArray()) {
                    allArrays = false;
                }
                if (!node.isObject()) {
                    allObjects = false;
                }
            }
            if (allArrays) {
                List<String> headers = new ArrayList<>();
                for (JsonNode header : root.get(0)) {
                    headers.add(jsonCell(header));
                }
                List<List<String>> rows = new ArrayList<>();
                for (int r = 1; r < root.size(); r++) {
                    List<String> row = new ArrayList<>();
                    for (JsonNode cell : root.get(r)) {
                        row.add(jsonCell(cell));
                    }
                    rows.add(row);
                }
                return new ConversionTable(headers, rows);
            }
            if (allObjects) {
                Set<String> headerSet = new LinkedHashSet<>();
                for (JsonNode node : root) {
                    node.fieldNames().forEachRemaining(headerSet::add);
                }
                List<String> headers = new ArrayList<>(headerSet);
                List<List<String>> rows = new ArrayList<>();
                for (JsonNode node : root) {
                    List<String> row = new ArrayList<>();
                    for (String header : headers) {
                        row.add(jsonCell(node.get(header)));
                    }
                    rows.add(row);
                }
                return new ConversionTable(headers, rows);
            }
            List<List<String>> rows = new ArrayList<>();
            for (JsonNode node : root) {
                rows.add(List.of(jsonCell(node)));
            }
            return new ConversionTable(List.of("Value"), rows);
        }
        return null;
    }

    private String jsonCell(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return "";
        }
        if (node.isTextual()) {
            return node.asText();
        }
        if (node.isContainerNode()) {
            try {
                return objectMapper.writeValueAsString(node);
            } catch (JsonProcessingException e) {
                return node.toString();
            }
        }
        return node.asText();
    }

    private ConversionTable parseDelimitedTable(String content) {
        String[] rawLines = content.split("\\r?\\n");
        List<String> lines = new ArrayList<>();
        for (String line : rawLines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || isMarkdownSeparator(trimmed)) {
                continue;
            }
            lines.add(trimmed);
        }
        if (lines.isEmpty()) {
            return new ConversionTable(List.of(), List.of());
        }

        String sample = lines.get(0);
        String delimiter = null;
        if (sample.contains("\t")) {
            delimiter = "\t";
        } else if (sample.contains("|")) {
            delimiter = "\\|";
        } else if (sample.contains(";")) {
            delimiter = ";";
        } else if (sample.contains(",")) {
            delimiter = ",";
        }

        List<List<String>> parsed = new ArrayList<>();
        int columns = 1;
        for (String line : lines) {
            List<String> cells = new ArrayList<>();
            if (delimiter == null) {
                cells.add(line);
            } else {
                String normalizedLine = line;
                if ("\\|".equals(delimiter) && normalizedLine.startsWith("|")) {
                    normalizedLine = normalizedLine.substring(1);
                }
                if ("\\|".equals(delimiter) && normalizedLine.endsWith("|")) {
                    normalizedLine = normalizedLine.substring(0, normalizedLine.length() - 1);
                }
                String[] parts = normalizedLine.split(delimiter, -1);
                for (String part : parts) {
                    cells.add(part.trim());
                }
            }
            columns = Math.max(columns, cells.size());
            parsed.add(cells);
        }

        List<String> headers = new ArrayList<>(parsed.get(0));
        while (headers.size() < columns) {
            headers.add("Column " + (headers.size() + 1));
        }
        List<List<String>> rows = new ArrayList<>();
        for (int r = 1; r < parsed.size(); r++) {
            List<String> row = new ArrayList<>(parsed.get(r));
            while (row.size() < columns) {
                row.add("");
            }
            rows.add(row);
        }
        return new ConversionTable(headers, rows);
    }

    private boolean isMarkdownSeparator(String line) {
        return line.matches("^[|\\s:\\-]+$") && line.contains("-");
    }

    // ---------------------------------------------------------------------
    // DOCX / TXT / JSON / SVG
    // ---------------------------------------------------------------------

    private BuiltConversion buildDocx(String originalFilename, String target, String aiContent,
                                      List<ConversionWarning> aiWarnings, int aiVerified) {
        String content = stripOuterFence(aiContent == null ? "" : aiContent);
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            String[] lines = content.split("\\r?\\n", -1);
            for (String rawLine : lines) {
                String line = rawLine.stripTrailing();
                if (line.trim().isEmpty()) {
                    document.createParagraph();
                    continue;
                }
                XWPFParagraph paragraph = document.createParagraph();
                XWPFRun run = paragraph.createRun();
                String trimmed = line.trim();
                if (trimmed.startsWith("### ")) {
                    run.setBold(true);
                    run.setFontSize(12);
                    run.setText(trimmed.substring(4));
                } else if (trimmed.startsWith("## ")) {
                    run.setBold(true);
                    run.setFontSize(14);
                    run.setText(trimmed.substring(3));
                } else if (trimmed.startsWith("# ")) {
                    run.setBold(true);
                    run.setFontSize(16);
                    run.setText(trimmed.substring(2));
                } else if (trimmed.startsWith("- ") || trimmed.startsWith("* ")) {
                    run.setText("• " + trimmed.substring(2));
                } else {
                    run.setText(trimmed);
                }
            }
            document.write(out);
            return new BuiltConversion(out.toByteArray(),
                outputFilename(originalFilename, target),
                DOCX_CONTENT_TYPE,
                validator.dedupeWarnings(aiWarnings),
                Math.max(0, aiVerified));
        } catch (IOException e) {
            throw new IllegalArgumentException("Could not build the DOCX document.", e);
        }
    }

    private BuiltConversion buildTxt(String originalFilename, String target, String aiContent,
                                     List<ConversionWarning> aiWarnings, int aiVerified) {
        String content = aiContent == null ? "" : aiContent;
        return new BuiltConversion(content.getBytes(StandardCharsets.UTF_8),
            outputFilename(originalFilename, target),
            "text/plain;charset=UTF-8",
            validator.dedupeWarnings(aiWarnings),
            Math.max(0, aiVerified));
    }

    private BuiltConversion buildJson(String originalFilename, String target, String aiContent,
                                      List<ConversionWarning> aiWarnings, int aiVerified) {
        String content = stripOuterFence(aiContent == null ? "" : aiContent).trim();
        String json;
        try {
            if (content.isEmpty()) {
                json = "{}";
            } else {
                JsonNode node = objectMapper.readTree(content);
                if (node == null || node.isMissingNode()) {
                    json = objectMapper.writerWithDefaultPrettyPrinter()
                        .writeValueAsString(Map.of("content", content));
                } else {
                    json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(node);
                }
            }
        } catch (IOException e) {
            try {
                json = objectMapper.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(Map.of("content", content));
            } catch (JsonProcessingException ex) {
                throw new IllegalArgumentException("Could not build the JSON document.", ex);
            }
        }
        return new BuiltConversion(json.getBytes(StandardCharsets.UTF_8),
            outputFilename(originalFilename, target),
            "application/json;charset=UTF-8",
            validator.dedupeWarnings(aiWarnings),
            Math.max(0, aiVerified));
    }

    private BuiltConversion buildSvg(String originalFilename, String target, String aiContent,
                                     List<ConversionWarning> aiWarnings, int aiVerified) {
        String content = stripOuterFence(aiContent == null ? "" : aiContent);
        byte[] sanitized = svgSanitizer.sanitize(content);
        return new BuiltConversion(sanitized,
            outputFilename(originalFilename, target),
            "image/svg+xml;charset=UTF-8",
            validator.dedupeWarnings(aiWarnings),
            Math.max(0, aiVerified));
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private String stripOuterFence(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            int lastFence = trimmed.lastIndexOf("```");
            if (firstNewline >= 0 && lastFence > firstNewline) {
                return trimmed.substring(firstNewline + 1, lastFence).trim();
            }
        }
        return raw;
    }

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
}
