package com.example.briefdrop.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * AI client backed by any OpenAI-compatible chat/completions endpoint.
 */
@Service
@ConditionalOnProperty(name = "briefdrop.ai.provider", havingValue = "openai")
public class OpenAiCompatibleAiClient implements AiClient {

    private static final String APPROVED = "APPROVED";
    private static final String NEEDS_FIX = "NEEDS_FIX";

    private static final String JSON_INSTRUCTION =
            "Yalnızca saf JSON döndür, başka açıklama ekleme. Şema: "
                    + "{\"status\":\"APPROVED\"|\"NEEDS_FIX\",\"feedback\":\"...\",\"suggestedEmailMessage\":\"...\"}. "
                    + "\"status\" yalnızca APPROVED veya NEEDS_FIX olabilir.";

    private static final String VERIFICATION_SYSTEM_PROMPT =
            "Sen bir brief denetleme asistanısın. "
                    + "Alan başlığı (fieldLabel) ve açıklaması (fieldDescription) net ve anlamlıysa sıkı içerik denetimi yap. "
                    + "Alan başlığı/açıklaması belirsiz, çok genel veya anlamsızsa (örn. \"asdf\", \"dosya 1\", \"test\") "
                    + "müşteriyi haksız yere reddetme; yalnızca temel sağlamlık kontrolü yap: metin/dosya boş değilse APPROVED döndür "
                    + "ve feedback içine mutlaka \"Alan açıklaması içerik denetimi için yeterince net olmadığından yalnızca temel format kontrolü yapıldı.\" notunu yaz. "
                    + JSON_INSTRUCTION;

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final String visionModel;

    public OpenAiCompatibleAiClient(
            @Value("${briefdrop.ai.base-url:}") String baseUrl,
            @Value("${briefdrop.ai.api-key:}") String apiKey,
            @Value("${briefdrop.ai.model:deepseek-v4.1-flash}") String model,
            @Value("${briefdrop.ai.vision-model:qwen3-vl-30b}") String visionModel,
            ObjectMapper objectMapper) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.apiKey = apiKey;
        this.model = model;
        this.visionModel = (visionModel == null || visionModel.isBlank()) ? model : visionModel;
        this.objectMapper = objectMapper;
        this.restClient = RestClient.create();
    }

    @Override
    public AiVerificationResult verifySubmission(String fieldLabel, String fieldDescription, String fieldType,
                                                 String textValue, String fileName, String mimeType, byte[] fileBytes) {
        boolean isPdf = isPdf(mimeType, fileName);
        boolean isImage = isImage(mimeType, fileName);

        String userContent;
        String selectedModel = model;

        if (isPdf && fileBytes != null && fileBytes.length > 0) {
            String extracted = extractPdfText(fileBytes);
            userContent = buildVerificationPrompt(fieldLabel, fieldDescription, fieldType, "PDF metni", extracted, fileName);
        } else if (isImage && fileBytes != null && fileBytes.length > 0) {
            selectedModel = visionModel;
            userContent = null;
        } else {
            String content = (textValue != null && !textValue.isBlank())
                    ? textValue
                    : "(metin yok, dosya adı: " + fileName + ")";
            userContent = buildVerificationPrompt(fieldLabel, fieldDescription, fieldType, "İçerik", content, fileName);
        }

        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(message("system", VERIFICATION_SYSTEM_PROMPT));
        if (isImage && userContent == null) {
            messages.add(messageWithImage(
                    buildVerificationPrompt(fieldLabel, fieldDescription, fieldType, "Görsel", "(görsel ektedir)", fileName),
                    mimeType,
                    fileBytes));
        } else {
            messages.add(message("user", userContent));
        }

        String raw = chat(selectedModel, messages);
        return parseVerification(raw);
    }

    @Override
    public String generateText(String systemPrompt, String userPrompt) {
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(message("system", systemPrompt == null ? "" : systemPrompt));
        messages.add(message("user", userPrompt == null ? "" : userPrompt));
        return chat(model, messages);
    }

    private String chat(String selectedModel, List<Map<String, Object>> messages) {
        if (baseUrl.isBlank() || apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                    "briefdrop.ai.provider=openai requires briefdrop.ai.base-url and briefdrop.ai.api-key to be set.");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", selectedModel);
        payload.put("messages", messages);
        payload.put("temperature", 0);

        String response = restClient.post()
                .uri(baseUrl + "/chat/completions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(String.class);

        return extractContent(response);
    }

    private String extractContent(String response) {
        try {
            JsonNode root = objectMapper.readTree(response);
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode() || content.isNull()) {
                return "";
            }
            return content.asText("");
        } catch (IOException e) {
            throw new IllegalStateException("AI yanıtı okunamadı", e);
        }
    }

    private AiVerificationResult parseVerification(String raw) {
        String cleaned = stripCodeFence(raw);
        try {
            JsonNode node = objectMapper.readTree(cleaned);
            String status = node.path("status").asText("").trim().toUpperCase(Locale.ROOT);
            if (!APPROVED.equals(status) && !NEEDS_FIX.equals(status)) {
                status = NEEDS_FIX;
            }
            String feedback = node.path("feedback").asText("");
            String suggestedEmailMessage = node.path("suggestedEmailMessage").asText("");
            return new AiVerificationResult(
                    status,
                    feedback,
                    suggestedEmailMessage.isBlank() ? null : suggestedEmailMessage);
        } catch (IOException e) {
            return new AiVerificationResult(
                    NEEDS_FIX,
                    "AI yanıtı çözümlenemedi. Ham yanıt: " + raw,
                    null);
        }
    }

    private String stripCodeFence(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            int lastFence = trimmed.lastIndexOf("```");
            if (firstNewline >= 0 && lastFence > firstNewline) {
                return trimmed.substring(firstNewline + 1, lastFence).trim();
            }
        }
        return trimmed;
    }

    private String buildVerificationPrompt(String fieldLabel, String fieldDescription, String fieldType,
                                           String contentLabel, String content, String fileName) {
        StringBuilder sb = new StringBuilder();
        sb.append("Alan: ").append(nullToEmpty(fieldLabel)).append('\n');
        sb.append("Açıklama: ").append(nullToEmpty(fieldDescription)).append('\n');
        sb.append("Alan tipi: ").append(nullToEmpty(fieldType)).append('\n');
        sb.append("Dosya adı: ").append(nullToEmpty(fileName)).append('\n');
        sb.append(contentLabel).append(":\n").append(nullToEmpty(content)).append('\n');
        sb.append('\n').append(JSON_INSTRUCTION);
        return sb.toString();
    }

    private Map<String, Object> message(String role, String content) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("role", role);
        map.put("content", content);
        return map;
    }

    private Map<String, Object> messageWithImage(String text, String mimeType, byte[] fileBytes) {
        String mediaType = (mimeType == null || mimeType.isBlank()) ? "image/png" : mimeType;
        String dataUrl = "data:" + mediaType + ";base64,"
                + Base64.getEncoder().encodeToString(fileBytes == null ? new byte[0] : fileBytes);

        Map<String, Object> imageUrl = new LinkedHashMap<>();
        imageUrl.put("url", dataUrl);

        List<Map<String, Object>> parts = new ArrayList<>();
        parts.add(Map.of("type", "text", "text", text));
        parts.add(Map.of("type", "image_url", "image_url", imageUrl));

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("role", "user");
        map.put("content", parts);
        return map;
    }

    private String extractPdfText(byte[] fileBytes) {
        try (PDDocument document = Loader.loadPDF(fileBytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(document);
            if (text == null) {
                return "";
            }
            return text.length() > 8000 ? text.substring(0, 8000) : text;
        } catch (IOException e) {
            return "(PDF metni çıkarılamadı: " + e.getMessage() + ")";
        }
    }

    private boolean isPdf(String mimeType, String fileName) {
        if (mimeType != null && mimeType.toLowerCase(Locale.ROOT).contains("application/pdf")) {
            return true;
        }
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    private boolean isImage(String mimeType, String fileName) {
        if (mimeType != null) {
            String m = mimeType.toLowerCase(Locale.ROOT);
            if (m.equals("image/png") || m.equals("image/jpeg") || m.equals("image/webp")) {
                return true;
            }
        }
        if (fileName != null) {
            String f = fileName.toLowerCase(Locale.ROOT);
            return f.endsWith(".png") || f.endsWith(".jpg") || f.endsWith(".jpeg") || f.endsWith(".webp");
        }
        return false;
    }

    private static String normalizeBaseUrl(String url) {
        if (url == null) {
            return "";
        }
        String trimmed = url.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
