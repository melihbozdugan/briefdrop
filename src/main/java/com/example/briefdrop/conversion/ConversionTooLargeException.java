package com.example.briefdrop.conversion;

/**
 * Raised when a file exceeds the in-memory conversion input limit. Mapped to
 * HTTP 413 by the conversion controller.
 */
public class ConversionTooLargeException extends RuntimeException {

    public ConversionTooLargeException(String message) {
        super(message);
    }
}
