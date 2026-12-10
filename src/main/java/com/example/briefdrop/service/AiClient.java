package com.example.briefdrop.service;

/**
 * Abstraction over the AI provider used by the brief verification engine.
 */
public interface AiClient {

    AiVerificationResult verifySubmission(String fieldLabel, String fieldDescription, String fieldType,
                                          String textValue, String fileName, String mimeType, byte[] fileBytes,
                                          String language);

    String generateText(String systemPrompt, String userPrompt);
}
