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
                                                 String textValue, String fileName, String mimeType, byte[] fileBytes) {
        String label = (fieldLabel == null || fieldLabel.isBlank()) ? "gönderilen içerik" : fieldLabel;
        String normalizedFileName = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);

        if (normalizedFileName.contains("bad")
                || normalizedFileName.contains("blur")
                || normalizedFileName.contains("wrong")) {
            String problem = "Yüklediğiniz dosya adı (" + fileName + ") içerik kalitesiyle ilgili bir sorun olduğunu düşündürüyor. "
                    + "Lütfen net, okunabilir ve doğru dosyayı yeniden yükleyin.";
            return new AiVerificationResult(NEEDS_FIX, problem, buildFixEmail(label, problem));
        }

        if (textValue != null && !textValue.isBlank() && textValue.trim().length() < 3) {
            String problem = "\"" + label + "\" alanı çok kısa görünüyor (en az 3 karakter bekleniyor). "
                    + "Lütfen biraz daha açıklayıcı bilgi paylaşın.";
            return new AiVerificationResult(NEEDS_FIX, problem, buildFixEmail(label, problem));
        }

        String feedback = "\"" + label + "\" alanı içerik olarak yeterli ve tutarlı görünüyor.";
        return new AiVerificationResult(APPROVED, feedback, null);
    }

    @Override
    public String generateText(String systemPrompt, String userPrompt) {
        return "Müşteri briefi özeti: Tüm temel alanlar incelendi, içerikler büyük ölçüde tutarlı. "
                + "Detaylı kontrol için ilgili bölümlere göz atabilirsiniz. (mock özet)";
    }

    private String buildFixEmail(String label, String problem) {
        return "Merhaba,\n\n\"" + label + "\" alanınızı inceledik. " + problem
                + "\n\nGüncellenmiş içeriği portal üzerinden tekrar yükleyebilirsiniz.\n\nTeşekkürler,\nBriefDrop Ekibi";
    }
}
