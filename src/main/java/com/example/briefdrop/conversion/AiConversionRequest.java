package com.example.briefdrop.conversion;

/**
 * Input handed to an {@link AiConversionClient}.
 *
 * @param sourceFilename    original uploaded filename
 * @param targetFormat      lowercase target extension (xlsx, docx, txt, json, svg)
 * @param inputBytes        raw source file bytes
 * @param sourceText        locally extracted digital text (PDF) or empty
 * @param digitalPdf        true when sourceText came from a digital PDF
 * @param customInstruction optional user instruction
 * @param handwritingHint   true when the user says the source contains handwriting
 */
public record AiConversionRequest(String sourceFilename,
                                  String targetFormat,
                                  byte[] inputBytes,
                                  String sourceText,
                                  boolean digitalPdf,
                                  String customInstruction,
                                  boolean handwritingHint) {
}
