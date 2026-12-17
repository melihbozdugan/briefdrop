package com.example.briefdrop.conversion;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConversionValidatorTest {

    private final ConversionValidator validator = new ConversionValidator();

    @Test
    void digitalPdfNumberMissingFromTableProducesWarning() {
        ConversionTable table = new ConversionTable(
            List.of("Item", "Amount"),
            List.of(
                List.of("Widget", "100"),
                List.of("Gadget", "250")));

        ValidationResult result = validator.validateTable(
            table, "Widget 100 Gadget 250 Shipping 45", true, List.of());

        assertEquals(table, result.table());
        assertTrue(result.warnings().stream()
                .anyMatch(w -> w.message().contains("45")),
            "Expected a warning for the missing source number 45");
        assertEquals(4, result.verifiedCellCount());
    }

    @Test
    void digitalPdfWithAllNumbersPresentProducesNoWarning() {
        ConversionTable table = new ConversionTable(
            List.of("Item", "Amount"),
            List.of(
                List.of("Widget", "100.00"),
                List.of("Gadget", "250")));

        ValidationResult result = validator.validateTable(
            table, "Widget 100 Gadget 250", true, List.of());

        assertTrue(result.warnings().isEmpty(), "Unexpected warnings: " + result.warnings());
    }

    @Test
    void scannedPdfSkipsNumberCrossCheck() {
        ConversionTable table = new ConversionTable(
            List.of("Item", "Amount"),
            List.of(List.of("Widget", "100")));

        ValidationResult result = validator.validateTable(
            table, "Shipping 45", false, List.of());

        assertTrue(result.warnings().isEmpty());
    }

    @Test
    void totalRowMismatchProducesWarningWithCellReference() {
        ConversionTable table = new ConversionTable(
            List.of("Item", "Amount"),
            List.of(
                List.of("A", "100"),
                List.of("B", "200"),
                List.of("Toplam", "350")));

        ValidationResult result = validator.validateTable(table, null, false, List.of());

        assertTrue(result.warnings().stream()
                .anyMatch(w -> "B4".equals(w.cell()) && w.message().contains("sum")),
            "Expected arithmetic total warning on B4, got " + result.warnings());
    }

    @Test
    void totalRowMatchingSumProducesNoWarning() {
        ConversionTable table = new ConversionTable(
            List.of("Item", "Amount"),
            List.of(
                List.of("A", "100"),
                List.of("B", "200"),
                List.of("Toplam", "300")));

        ValidationResult result = validator.validateTable(table, null, false, List.of());

        assertTrue(result.warnings().isEmpty(), "Unexpected warnings: " + result.warnings());
    }

    @Test
    void duplicateWarningsAreCollapsed() {
        List<ConversionWarning> warnings = new ArrayList<>();
        warnings.add(new ConversionWarning("b3", "Check value"));
        warnings.add(new ConversionWarning("B3", "check value "));
        warnings.add(new ConversionWarning("", "Check value"));
        warnings.add(new ConversionWarning("", "Check value"));

        List<ConversionWarning> deduped = validator.dedupeWarnings(warnings);

        assertEquals(2, deduped.size());
        assertEquals("B3", deduped.get(0).cell());
        assertEquals("Check value", deduped.get(1).message());
    }

    @Test
    void parseNumberHandlesCurrencyAndSeparators() {
        assertEquals("1250.50", validator.parseNumber("$1.250,50").toPlainString());
        assertEquals("1250.50", validator.parseNumber("1,250.50").toPlainString());
        assertEquals("12.5", validator.parseNumber("12,5").toPlainString());
        assertEquals("1250", validator.parseNumber("1.250").toPlainString());
        assertEquals("1250", validator.parseNumber("1,250").toPlainString());
    }

    @Test
    void digitalPdfDateAndReferenceCodesDoNotProduceFalsePositives() {
        ConversionTable table = new ConversionTable(
            List.of("Ürün / Hizmet", "Tutar (TL)"),
            List.of(
                List.of("Web Tasarım", "12.500,00"),
                List.of("Toplam", "12.500,00")));

        String source = "QA INVOICE / FATURA\n"
            + "Fatura No: QA-2026-001\n"
            + "Tarih: 17.12.2026\n"
            + "Teslim: 17/12/2026\n"
            + "Vade: 2026-12-17\n"
            + "Referans: INV-2026-04\n"
            + "Web Tasarım 12.500,00 TL\n"
            + "Toplam 12.500,00 TL";

        ValidationResult result = validator.validateTable(table, source, true, List.of());

        assertTrue(result.warnings().isEmpty(),
            "Dates and reference codes must not produce false positives: " + result.warnings());
    }

    @Test
    void digitalPdfRealAmountMismatchStillProducesWarning() {
        ConversionTable table = new ConversionTable(
            List.of("Ürün / Hizmet", "Tutar (TL)"),
            List.of(
                List.of("Web Tasarım", "12.900,00"),
                List.of("Toplam", "12.900,00")));

        String source = "Fatura No: QA-2026-001\n"
            + "Tarih: 17.12.2026\n"
            + "Web Tasarım 12.500,00 TL\n"
            + "Toplam 12.500,00 TL";

        ValidationResult result = validator.validateTable(table, source, true, List.of());

        assertTrue(result.warnings().stream()
                .anyMatch(w -> w.message().contains("12.500,00")),
            "Expected a warning for the mismatched source amount 12.500,00, got " + result.warnings());
        assertTrue(result.warnings().stream()
                .noneMatch(w -> w.message().contains("-2026") || w.message().contains("17.12.2026")),
            "Date/reference fragments must stay filtered: " + result.warnings());
    }

    @Test
    void verifiedCellCountIgnoresBlankCells() {
        ConversionTable table = new ConversionTable(
            List.of("A", "B"),
            List.of(
                List.of("x", ""),
                List.of(" ", "y"),
                List.of("z", "w")));

        assertEquals(4, validator.countVerifiedCells(table));
    }
}
