package com.example.briefdrop.conversion;

/**
 * A single output format offered for a source file.
 *
 * @param targetFormat canonical lowercase extension without dot (for example {@code "pdf"})
 * @param label        short human-readable label shown in the UI
 * @param mode         conversion strategy used to produce this format
 */
public record TargetFormatOption(String targetFormat, String label, ConversionMode mode) {
}
