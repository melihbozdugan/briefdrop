package com.example.briefdrop.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Guards the AI prompt contract: an empty field description means "no custom
 * rule", so the model must stay lenient and must not invent requirements.
 */
class VerificationPromptTest {

    private OpenAiCompatibleAiClient client;

    @BeforeEach
    void setUp() {
        client = new OpenAiCompatibleAiClient(
                "", "", "test-model", "test-vision-model",
                mock(OcrService.class), new ObjectMapper());
    }

    @Test
    void emptyDescriptionProducesLenientPrompt() {
        String prompt = client.buildVerificationPrompt(
                "Company Logo", "   ", "FILE", "File name", "logo.png", "logo.png", "en");

        assertTrue(prompt.contains("(no custom rule provided)"));
        assertTrue(prompt.contains("Do not invent strict requirements"));
        assertTrue(prompt.contains("field label"));
        assertFalse(prompt.contains("Strictly enforce"));
    }

    @Test
    void nullDescriptionProducesLenientPrompt() {
        String prompt = client.buildVerificationPrompt(
                "About Us", null, "TEXT", "Content", "We build things.", null, "en");

        assertTrue(prompt.contains("(no custom rule provided)"));
        assertTrue(prompt.contains("only check logical consistency with the field label"));
        assertFalse(prompt.contains("Strictly enforce"));
    }

    @Test
    void filledDescriptionProducesStrictPromptWithUserRule() {
        String prompt = client.buildVerificationPrompt(
                "Company Logo", "Transparent PNG, min 2000px wide", "FILE",
                "File name", "logo.png", "logo.png", "en");

        assertTrue(prompt.contains("Transparent PNG, min 2000px wide"));
        assertTrue(prompt.contains("Strictly enforce"));
        assertFalse(prompt.contains("Do not invent strict requirements"));
    }

    @Test
    void turkishEmptyDescriptionUsesFlexibleInstruction() {
        String prompt = client.buildVerificationPrompt(
                "Şirket Logosu", "", "FILE", "Dosya adı", "logo.png", "logo.png", "tr");

        assertTrue(prompt.contains("(özel kural verilmedi)"));
        assertTrue(prompt.contains("gereksinimler uydurma"));
        assertFalse(prompt.contains("sıkı biçimde denetle"));
    }

    @Test
    void turkishFilledDescriptionUsesStrictInstruction() {
        String prompt = client.buildVerificationPrompt(
                "Şirket Logosu", "Şeffaf PNG, en az 2000px", "FILE",
                "Dosya adı", "logo.png", "logo.png", "tr");

        assertTrue(prompt.contains("Şeffaf PNG, en az 2000px"));
        assertTrue(prompt.contains("sıkı biçimde denetle"));
        assertFalse(prompt.contains("gereksinimler uydurma"));
    }

    @Test
    void systemPromptDescribesBothModes() {
        String english = client.verificationSystemPrompt("en");
        assertTrue(english.contains("field description/AI rule is empty"));
        assertTrue(english.contains("strictly enforce"));

        String turkish = client.verificationSystemPrompt("tr");
        assertTrue(turkish.contains("özel bir kural yazmamıştır"));
        assertTrue(turkish.contains("sıkı biçimde denetle"));
    }
}
