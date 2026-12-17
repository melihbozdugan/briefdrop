package com.example.briefdrop.conversion;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
 * Cross-checks AI-generated tabular output against the source document.
 *
 * <p>Checks performed:
 * <ul>
 *   <li>Every number found in digital PDF text must appear somewhere in the
 *       generated table.</li>
 *   <li>A row labelled as a total/sum must equal the arithmetic sum of the
 *       numeric values in the rows above it.</li>
 *   <li>Duplicate warnings are collapsed.</li>
 * </ul>
 */
@Component
public class ConversionValidator {

    private static final Pattern NUMBER_TOKEN = Pattern.compile("(?<![A-Za-z0-9])[-+]?\\d(?:[\\d.,]*\\d)?(?![A-Za-z0-9])");
    private static final Pattern DATE_TOKEN = Pattern.compile(
        "(?<![\\d])(?:\\d{1,2}[./]\\d{1,2}[./]\\d{4}|\\d{4}-\\d{1,2}-\\d{1,2})(?![\\d])");
    private static final Pattern REFERENCE_CODE_TOKEN = Pattern.compile(
        "(?<![A-Za-z0-9-])(?=[A-Za-z0-9-]*[A-Za-z])[A-Za-z0-9]+(?:-[A-Za-z0-9]+)+(?![A-Za-z0-9-])");
    private static final BigDecimal TOLERANCE = new BigDecimal("0.005");
    private static final List<String> TOTAL_LABELS = List.of(
        "toplam", "total", "sum", "genel toplam", "grand total", "ara toplam", "subtotal", "grandtotal");

    /**
     * Validates the table and returns the warnings (AI + cross-check), cleaned
     * table and the number of non-empty data cells.
     */
    public ValidationResult validateTable(ConversionTable table, String sourceText,
                                          boolean digitalPdf, List<ConversionWarning> aiWarnings) {
        ConversionTable safeTable = table == null ? new ConversionTable(List.of(), List.of()) : table;
        List<ConversionWarning> warnings = new ArrayList<>();
        if (aiWarnings != null) {
            warnings.addAll(aiWarnings);
        }

        if (digitalPdf && sourceText != null && !sourceText.isBlank()) {
            crossCheckPdfNumbers(safeTable, sourceText, warnings);
        }
        checkTotalRows(safeTable, warnings);

        List<ConversionWarning> deduped = dedupeWarnings(warnings);
        return new ValidationResult(safeTable, deduped, countVerifiedCells(safeTable));
    }

    /** Removes duplicate warnings while preserving the first-seen order. */
    public List<ConversionWarning> dedupeWarnings(List<ConversionWarning> warnings) {
        if (warnings == null || warnings.isEmpty()) {
            return List.of();
        }
        Map<String, ConversionWarning> unique = new LinkedHashMap<>();
        for (ConversionWarning warning : warnings) {
            if (warning == null || warning.message().isBlank()) {
                continue;
            }
            String key = warning.cell().trim().toUpperCase(Locale.ROOT)
                + "|" + warning.message().trim().toLowerCase(Locale.ROOT);
            unique.putIfAbsent(key, warning);
        }
        return List.copyOf(unique.values());
    }

    /** Counts non-blank data cells (headers are not included). */
    public int countVerifiedCells(ConversionTable table) {
        if (table == null) {
            return 0;
        }
        int count = 0;
        for (List<String> row : table.rows()) {
            for (String value : row) {
                if (value != null && !value.trim().isEmpty()) {
                    count++;
                }
            }
        }
        return count;
    }

    private void crossCheckPdfNumbers(ConversionTable table, String sourceText, List<ConversionWarning> warnings) {
        Set<String> tableNumbers = new LinkedHashSet<>();
        for (List<String> row : table.rows()) {
            for (String value : row) {
                BigDecimal number = parseNumber(value);
                if (number != null) {
                    tableNumbers.add(normalize(number));
                }
            }
        }

        String scrubbedText = scrubNonNumericTokens(sourceText);
        Set<String> seenTokens = new LinkedHashSet<>();
        Matcher matcher = NUMBER_TOKEN.matcher(scrubbedText);
        while (matcher.find()) {
            String token = matcher.group();
            if (token.length() <= 1 || !seenTokens.add(token)) {
                continue;
            }
            BigDecimal number = parseNumber(token);
            if (number == null) {
                continue;
            }
            String normalized = normalize(number);
            if (!tableNumbers.contains(normalized)) {
                warnings.add(new ConversionWarning("",
                    "Source number '" + token + "' was not found in the converted output."));
            }
        }
    }

    /**
     * Masks dates and alphanumeric reference codes (for example
     * {@code QA-2026-001}, {@code INV-2026-04}) so their fragments are never
     * mistaken for monetary amounts during the digital-PDF cross-check.
     */
    private String scrubNonNumericTokens(String sourceText) {
        String withoutCodes = REFERENCE_CODE_TOKEN.matcher(sourceText).replaceAll(" ");
        return DATE_TOKEN.matcher(withoutCodes).replaceAll(" ");
    }

    private void checkTotalRows(ConversionTable table, List<ConversionWarning> warnings) {
        List<List<String>> rows = table.rows();
        if (rows.isEmpty()) {
            return;
        }
        int columns = table.columnCount();
        for (int r = 0; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            if (!isTotalRow(row)) {
                continue;
            }
            for (int c = 0; c < columns; c++) {
                BigDecimal total = c < row.size() ? parseNumber(row.get(c)) : null;
                if (total == null) {
                    continue;
                }
                BigDecimal sum = BigDecimal.ZERO;
                int numericRows = 0;
                for (int above = 0; above < r; above++) {
                    List<String> previous = rows.get(above);
                    if (isTotalRow(previous)) {
                        continue;
                    }
                    BigDecimal value = c < previous.size() ? parseNumber(previous.get(c)) : null;
                    if (value != null) {
                        sum = sum.add(value);
                        numericRows++;
                    }
                }
                if (numericRows == 0) {
                    continue;
                }
                if (sum.subtract(total).abs().compareTo(TOLERANCE) > 0) {
                    String cell = cellRef(r, c);
                    warnings.add(new ConversionWarning(cell,
                        "Total in " + cell + " (" + plain(total) + ") does not match the column sum ("
                            + plain(sum) + ")."));
                }
            }
        }
    }

    private boolean isTotalRow(List<String> row) {
        if (row == null) {
            return false;
        }
        for (String value : row) {
            if (value == null || value.isBlank()) {
                continue;
            }
            String normalized = value.trim().toLowerCase(Locale.ROOT);
            for (String label : TOTAL_LABELS) {
                if (normalized.equals(label) || normalized.startsWith(label + " ")
                    || normalized.startsWith(label + ":") || normalized.startsWith(label + " (")) {
                    return true;
                }
            }
            // Only the first non-empty cell is treated as the row label.
            return false;
        }
        return false;
    }

    /** Parses numeric cell values tolerating currency symbols and thousand/decimal separators. */
    public BigDecimal parseNumber(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        // Strip currency symbols and whitespace, keeping digits, separators and sign.
        value = value.replaceAll("[^0-9.,+\\-]", "");
        if (value.isEmpty() || value.equals("+") || value.equals("-") || value.equals(".") || value.equals(",")) {
            return null;
        }
        int lastDot = value.lastIndexOf('.');
        int lastComma = value.lastIndexOf(',');
        String normalized;
        if (lastDot >= 0 && lastComma >= 0) {
            if (lastComma > lastDot) {
                // 1.250,50 -> 1250.50
                normalized = value.replace(".", "").replace(',', '.');
            } else {
                // 1,250.50 -> 1250.50
                normalized = value.replace(",", "");
            }
        } else if (lastComma >= 0) {
            normalized = parseSingleSeparator(value, ',');
        } else if (lastDot >= 0) {
            normalized = parseSingleSeparator(value, '.');
        } else {
            normalized = value;
        }
        try {
            return new BigDecimal(normalized);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String parseSingleSeparator(String value, char separator) {
        int first = value.indexOf(separator);
        int last = value.lastIndexOf(separator);
        int digitsAfter = value.length() - last - 1;
        if (first == last) {
            // A single separator is thousands grouping when exactly 3 digits follow.
            if (digitsAfter == 3 && value.length() > 4) {
                return value.replace(String.valueOf(separator), "");
            }
            return value.replace(separator, '.');
        }
        // Multiple separators: all are thousands grouping (e.g. 1.250.000).
        return value.replace(String.valueOf(separator), "");
    }

    private String normalize(BigDecimal value) {
        return value.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    /** Converts zero-based row/column indexes to an Excel-style reference (data row 0 is row 2). */
    public String cellRef(int rowIndex, int columnIndex) {
        StringBuilder letters = new StringBuilder();
        int col = columnIndex;
        do {
            letters.insert(0, (char) ('A' + (col % 26)));
            col = col / 26 - 1;
        } while (col >= 0);
        return letters + String.valueOf(rowIndex + 2);
    }
}
