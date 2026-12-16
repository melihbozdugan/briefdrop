package com.example.briefdrop.conversion;

/**
 * Result of an in-memory file conversion.
 *
 * @param bytes          converted file contents
 * @param outputFilename safe download filename with the new extension
 * @param contentType    MIME type of the converted content
 */
public record ConvertedFileResult(byte[] bytes, String outputFilename, String contentType) {
}
