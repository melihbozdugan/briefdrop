package com.example.briefdrop.conversion;

/**
 * How a target format is produced: purely deterministic in-memory conversion
 * ({@link #DETERMINISTIC}) or an AI-assisted transformation ({@link #AI}).
 */
public enum ConversionMode {
    DETERMINISTIC,
    AI
}
