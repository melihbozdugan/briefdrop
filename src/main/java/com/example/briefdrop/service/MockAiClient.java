package com.example.briefdrop.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * Deterministic, offline AI client used for local development and tests.
 * It never calls an external API.
 */
@Service
@ConditionalOnProperty(name = "briefdrop.ai.provider", havingValue = "mock", matchIfMissing = true)
public class MockAiClient implements AiClient {

    private static final String APPROVED = "APPROVED";
    private static final String NEEDS_FIX = "NEEDS_FIX";

    @Override
    public AiVerificationResult verifySubmission(String fieldLabel, String fieldDescription, String fieldType,
                                                 String textValue, String fileName, String mimeType, byte[] fileBytes,
                                                 String language) {
        boolean tr = AiLanguage.isTurkish(language);
        String label = (fieldLabel == null || fieldLabel.isBlank())
                ? (tr ? "gönderilen içerik" : "submitted content")
                : fieldLabel;
        String normalizedFileName = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);

        if (normalizedFileName.contains("bad")
                || normalizedFileName.contains("blur")
                || normalizedFileName.contains("wrong")) {
            String problem = tr
                    ? "Yüklediğiniz dosya adı (" + fileName + ") içerik kalitesiyle ilgili bir sorun olduğunu düşündürüyor. "
                            + "Lütfen net, okunabilir ve doğru dosyayı yeniden yükleyin."
                    : "The uploaded file name (" + fileName + ") suggests a content quality issue. "
                            + "Please re-upload a clear, readable and correct file.";
            return new AiVerificationResult(NEEDS_FIX, problem, buildFixEmail(label, problem, tr));
        }

        if (textValue != null && !textValue.isBlank() && textValue.trim().length() < 3) {
            String problem = tr
                    ? "\"" + label + "\" alanı çok kısa görünüyor (en az 3 karakter bekleniyor). "
                            + "Lütfen biraz daha açıklayıcı bilgi paylaşın."
                    : "The \"" + label + "\" field looks too short (at least 3 characters expected). "
                            + "Please share a bit more detail.";
            return new AiVerificationResult(NEEDS_FIX, problem, buildFixEmail(label, problem, tr));
        }

        String feedback = tr
                ? "\"" + label + "\" alanı içerik olarak yeterli ve tutarlı görünüyor."
                : "The \"" + label + "\" field looks sufficient and consistent.";
        return new AiVerificationResult(APPROVED, feedback, null);
    }

    @Override
    public String generateText(String systemPrompt, String userPrompt) {
        boolean english = systemPrompt != null
                && systemPrompt.toLowerCase(Locale.ROOT).contains("english");
        return english
                ? "Client brief summary: All key fields were reviewed and the content is largely consistent. "
                        + "Check the relevant sections for details. (mock summary)"
                : "Müşteri briefi özeti: Tüm temel alanlar incelendi, içerikler büyük ölçüde tutarlı. "
                        + "Detaylı kontrol için ilgili bölümlere göz atabilirsiniz. (mock özet)";
    }

    private String buildFixEmail(String label, String problem, boolean tr) {
        if (tr) {
            return "Merhaba,\n\n\"" + label + "\" alanınızı inceledik. " + problem
                    + "\n\nGüncellenmiş içeriği portal üzerinden tekrar yükleyebilirsiniz.\n\nTeşekkürler,\nBriefDrop Ekibi";
        }
        return "Hello,\n\nWe reviewed your \"" + label + "\" field. " + problem
                + "\n\nYou can re-upload the updated content through the portal.\n\nThanks,\nBriefDrop Team";
    }
}
