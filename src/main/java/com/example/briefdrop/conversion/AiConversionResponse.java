package com.example.briefdrop.conversion;

import java.util.List;

/**
 * Raw result returned by an {@link AiConversionClient} before output building.
 *
 * @param content           target-format content (for XLSX a JSON table)
 * @param warnings          warnings reported by the model
 * @param verifiedCellCount number of cells the model reports as verified
 */
public record AiConversionResponse(String content, List<ConversionWarning> warnings, int verifiedCellCount) {

    public AiConversionResponse {
        content = content == null ? "" : content;
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        verifiedCellCount = Math.max(0, verifiedCellCount);
    }
}
