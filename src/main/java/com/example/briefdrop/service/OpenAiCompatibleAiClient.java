package com.example.briefdrop.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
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

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleAiClient.class);

    private static final String APPROVED = "APPROVED";
    private static final String NEEDS_FIX = "NEEDS_FIX";

    private static final String JSON_SCHEMA =
            "{\"status\":\"APPROVED\"|\"NEEDS_FIX\",\"feedback\":\"...\",\"suggestedEmailMessage\":\"...\"}";

    private String jsonInstruction(String language) {
        if (AiLanguage.isTurkish(language)) {
            return "Yalnızca saf JSON döndür, başka açıklama ekleme. Şema: " + JSON_SCHEMA + ". "
                    + "\"status\" yalnızca APPROVED veya NEEDS_FIX olabilir. "
                    + "\"feedback\" ve \"suggestedEmailMessage\" değerlerini doğal ve profesyonel Türkçe yaz.";
        }
        return "Return only raw JSON with no extra explanation. Schema: " + JSON_SCHEMA + ". "
                + "\"status\" must be either APPROVED or NEEDS_FIX. "
                + "Write the values of \"feedback\" and \"suggestedEmailMessage\" in natural, professional English.";
    }

    String verificationSystemPrompt(String language) {
        if (AiLanguage.isTurkish(language)) {
            return "Sen bir brief denetleme asistanısın. İki mod vardır. "
                    + "(1) Alan açıklaması/AI kuralı boşsa kullanıcı özel bir kural yazmamıştır. "
                    + "Kendi kafandan katı gereksinimler uydurma (ör. şeffaf arka plan, belirli çözünürlük, teslim tarihi, imza gibi istenmemiş şartlar yüzünden reddetme). "
                    + "Yalnızca yüklenen dosya/metnin alan başlığıyla (Field Label) mantıksal olarak uyumlu, okunabilir ve geçerli olup olmadığını kontrol et. "
                    + "Tamamen alakasız belge, boş içerik veya bozuk/okunamayan dosya varsa uyar; başlığa uygunsa onayla. "
                    + "(2) Alan açıklaması/AI kuralı doluysa hem alan başlığını hem de kullanıcının yazdığı açıklama/kuralları sıkı biçimde denetle ve eksik/hatalı şartları net biçimde bildir. "
                    + "Tüm yanıtı doğal ve profesyonel Türkçe yaz; JSON anahtar adlarını değiştirme. "
                    + jsonInstruction(language);
        }
        return "You are a brief review assistant. There are two modes. "
                + "(1) When the field description/AI rule is empty, the user has not written any custom rule. "
                + "Do not invent strict requirements of your own (for example, do not reject because of unrequested transparent background, specific resolution, deadline or signature requirements). "
                + "Only check whether the uploaded file/text is logically consistent with the field label, readable and valid. "
                + "Warn about a completely unrelated document, empty content or a corrupt/unreadable file; approve it when it matches the label. "
                + "(2) When the field description/AI rule is filled in, strictly enforce both the field label and the description/rules the user wrote, and clearly report missing or incorrect requirements. "
                + "Write the entire response in natural, professional English; do not change JSON key names. "
                + jsonInstruction(language);
    }

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final OcrService ocrService;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final String visionModel;

    public OpenAiCompatibleAiClient(
            @Value("${briefdrop.ai.base-url:}") String baseUrl,
            @Value("${briefdrop.ai.api-key:}") String apiKey,
            @Value("${briefdrop.ai.model:deepseek-v4.1-flash}") String model,
            @Value("${briefdrop.ai.vision-model:qwen3-vl-30b}") String visionModel,
            OcrService ocrService,
            ObjectMapper objectMapper) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.apiKey = apiKey;
        this.model = model;
        this.visionModel = (visionModel == null || visionModel.isBlank()) ? model : visionModel;
        this.ocrService = ocrService;
        this.objectMapper = objectMapper;
        this.restClient = RestClient.create();
    }

    @Override
    public AiVerificationResult verifySubmission(String fieldLabel, String fieldDescription, String fieldType,
                                                 String textValue, String fileName, String mimeType, byte[] fileBytes,
                                                 String language) {
        boolean isPdf = isPdf(mimeType, fileName);
        boolean isImage = isImage(mimeType, fileName);

        String userContent;
        String selectedModel = model;
        String imageOcrText = "";

        if (isPdf && fileBytes != null && fileBytes.length > 0) {
            String extracted = extractPdfContent(fileBytes, language);
            userContent = buildVerificationPrompt(fieldLabel, fieldDescription, fieldType,
                    AiLanguage.pick(language, "PDF metni", "PDF text"), extracted, fileName, language);
        } else if (isImage && fileBytes != null && fileBytes.length > 0) {
            selectedModel = visionModel;
            imageOcrText = ocrService.extractFromImage(fileBytes, mimeType);
            userContent = null;
        } else {
            String content = (textValue != null && !textValue.isBlank())
                    ? textValue
                    : AiLanguage.pick(language, "(metin yok, dosya adı: " + fileName + ")",
                            "(no text, file name: " + fileName + ")");
            userContent = buildVerificationPrompt(fieldLabel, fieldDescription, fieldType,
                    AiLanguage.pick(language, "İçerik", "Content"), content, fileName, language);
        }

        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(message("system", verificationSystemPrompt(language)));
        if (isImage && userContent == null) {
            String imageContent = AiLanguage.pick(language, "(görsel ektedir)", "(image attached)");
            if (imageOcrText != null && !imageOcrText.isBlank()) {
                imageContent += "\n\n"
                        + AiLanguage.pick(language, "OCR ile çıkarılan metin", "Text extracted by OCR")
                        + ":\n" + imageOcrText;
            }
            messages.add(messageWithImage(
                    buildVerificationPrompt(fieldLabel, fieldDescription, fieldType,
                            AiLanguage.pick(language, "Görsel", "Image"),
                            imageContent,
                            fileName, language),
                    mimeType,
                    fileBytes));
        } else {
            messages.add(message("user", userContent));
        }

        String raw = chat(selectedModel, messages);
        return parseVerification(raw, language);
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
                .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .exchange((request, res) -> {
                    int status = res.getStatusCode().value();
                    byte[] bytes = res.getBody().readAllBytes();
                    if (status >= 200 && status < 300) {
                        return new String(bytes, StandardCharsets.UTF_8);
                    }
                    if (status >= 400 && status < 500) {
                        throw HttpClientErrorException.create(
                                res.getStatusCode(), res.getStatusText(), res.getHeaders(), bytes, StandardCharsets.UTF_8);
                    }
                    if (status >= 500) {
                        throw HttpServerErrorException.create(
                                res.getStatusCode(), res.getStatusText(), res.getHeaders(), bytes, StandardCharsets.UTF_8);
                    }
                    return new String(bytes, StandardCharsets.UTF_8);
                });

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

    private AiVerificationResult parseVerification(String raw, String language) {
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
            // Log the raw provider response for operators, but never expose it
            // to the client: it can contain prompt fragments or internal data.
            log.warn("AI verification response could not be parsed: {}", raw, e);
            return new AiVerificationResult(
                    NEEDS_FIX,
                    AiLanguage.pick(language,
                            "AI yanıtı işlenemedi. Lütfen tekrar deneyin.",
                            "The AI response could not be processed. Please try again."),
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

    String buildVerificationPrompt(String fieldLabel, String fieldDescription, String fieldType,
                                   String contentLabel, String content, String fileName, String language) {
        boolean hasCustomRules = fieldDescription != null && !fieldDescription.isBlank();
        String description = hasCustomRules
                ? fieldDescription.trim()
                : AiLanguage.pick(language, "(özel kural verilmedi)", "(no custom rule provided)");

        StringBuilder sb = new StringBuilder();
        sb.append(AiLanguage.pick(language, "Alan: ", "Field: ")).append(nullToEmpty(fieldLabel)).append('\n');
        sb.append(AiLanguage.pick(language, "Açıklama: ", "Description: ")).append(description).append('\n');
        sb.append(AiLanguage.pick(language, "Alan tipi: ", "Field type: ")).append(nullToEmpty(fieldType)).append('\n');
        sb.append(AiLanguage.pick(language, "Dosya adı: ", "File name: ")).append(nullToEmpty(fileName)).append('\n');
        sb.append(contentLabel).append(":\n").append(nullToEmpty(content)).append('\n');
        sb.append('\n').append(hasCustomRules
                ? strictRuleInstruction(language)
                : basicRuleInstruction(language));
        sb.append('\n').append(jsonInstruction(language));
        return sb.toString();
    }

    /**
     * Used when the field has no description: the user did not ask for any special
     * requirement, so the model must not invent one.
     */
    private String basicRuleInstruction(String language) {
        if (AiLanguage.isTurkish(language)) {
            return "Kullanıcı özel bir kural yazmamıştır. Kendi kafandan katı gereksinimler uydurma; "
                    + "yalnızca alan başlığıyla mantıksal uyumu, okunabilirliği ve geçerliliği kontrol et. "
                    + "Başlığa uygunsa onayla; yalnızca tamamen alakasız, boş veya bozuk/okunamayan içerikte uyar.";
        }
        return "The user did not write any custom rule. Do not invent strict requirements; "
                + "only check logical consistency with the field label, readability and validity. "
                + "Approve it when it matches the label; warn only for completely unrelated, empty or corrupt/unreadable content.";
    }

    /**
     * Used when the field description is filled in: treat it as a hard rule set.
     */
    private String strictRuleInstruction(String language) {
        if (AiLanguage.isTurkish(language)) {
            return "Kullanıcı özel kurallar yazmıştır. Alan başlığını ve yukarıdaki açıklama/kuralları "
                    + "birlikte sıkı biçimde denetle; eksik veya hatalı şartları net biçimde bildir.";
        }
        return "The user provided custom rules. Strictly enforce both the field label and the description/rules above; "
                + "clearly report any missing or incorrect requirements.";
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

    /**
     * Extracts PDF content for verification. Local PDFBox text is preferred; if
     * the document is (nearly) text-free it is treated as scanned and routed
     * through {@code dots-ocr}.
     */
    private String extractPdfContent(byte[] fileBytes, String language) {
        String localText = extractPdfText(fileBytes, language);
        boolean scanned = localText == null
                || localText.trim().length() < ocrService.getMinPdfTextLength();
        if (!scanned) {
            return localText;
        }

        String ocrText = ocrService.extractFromPdf(fileBytes);
        if (ocrText != null && !ocrText.isBlank()) {
            return ocrText;
        }
        return localText;
    }

    private String extractPdfText(byte[] fileBytes, String language) {
        try (PDDocument document = Loader.loadPDF(fileBytes)) {
            PDFTextStripper stripper = new PDFTextStripper();
            String text = stripper.getText(document);
            if (text == null) {
                return "";
            }
            return text.length() > 8000 ? text.substring(0, 8000) : text;
        } catch (IOException e) {
            return AiLanguage.pick(language,
                    "(PDF metni çıkarılamadı: " + e.getMessage() + ")",
                    "(could not extract PDF text: " + e.getMessage() + ")");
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
