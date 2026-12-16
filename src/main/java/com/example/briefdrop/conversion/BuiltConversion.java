package com.example.briefdrop.conversion;

import java.util.List;

/**
 * Built AI conversion output plus validation metadata persisted on the job.
 */
public record BuiltConversion(byte[] bytes,
                              String outputFilename,
                              String contentType,
                              List<ConversionWarning> warnings,
                              int verifiedCellCount) {
}
