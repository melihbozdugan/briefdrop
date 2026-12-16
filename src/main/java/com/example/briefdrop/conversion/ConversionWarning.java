package com.example.briefdrop.conversion;

/**
 * A verification warning attached to an AI conversion result.
 *
 * @param cell    Excel-style cell reference such as {@code "B3"}, or an empty
 *                string for a document-level warning
 * @param message human-readable warning text
 */
public record ConversionWarning(String cell, String message) {

    public ConversionWarning {
        cell = cell == null ? "" : cell.trim().toUpperCase(java.util.Locale.ROOT);
        message = message == null ? "" : message.trim();
    }
}
