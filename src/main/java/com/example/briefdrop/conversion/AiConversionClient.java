package com.example.briefdrop.conversion;

/**
 * Provider abstraction for AI-assisted file conversion (EVREN in production,
 * deterministic mock in tests/local development).
 */
public interface AiConversionClient {

    AiConversionResponse convert(AiConversionRequest request);
}
