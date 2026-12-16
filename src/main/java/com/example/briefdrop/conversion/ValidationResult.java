package com.example.briefdrop.conversion;

import java.util.List;

/**
 * Result of validating an AI-generated table against the source document.
 */
public record ValidationResult(ConversionTable table, List<ConversionWarning> warnings, int verifiedCellCount) {
}
