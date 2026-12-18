package com.example.briefdrop.conversion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * EVREN-backed AI conversion client.
 *
 * <p>Digital PDF text is read locally with PDFBox; scanned PDFs and images go
 * through {@code dots-ocr} via the configured {@code /ocr} endpoint with a
 * {@code gemma-4-31b} OpenAI-compatible vision fallback. The actual conversion
 * uses the configured conversion model and expects a strict JSON envelope:
 * {@code {"content": ..., "warnings": [{"cell": "B2", "message": "..."}], "verifiedCellCount": 0}}.</p>
 */
@Service
@ConditionalOnProperty(name = "briefdrop.ai.provider", havingValue = "openai")
public class EvrenConversionClient implements AiConversionClient {

    private static final Logger log = LoggerFactory.getLogger(EvrenConversionClient.class);
    private static final int OCR_PDF_DPI = 150;
    private static final int MIN_USABLE_PDF_TEXT_LENGTH = 50;

    private final RestClient ocrRestClient;
    private final RestClient chatRestClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final String visionModel;
    private final String ocrModel;
    private final String ocrPath;
    private final String fallbackOcrModel;
    private final int maxPdfPages;

    public EvrenConversionClient(
            @Value("${briefdrop.ai.conversion.base-url:${briefdrop.ai.base-url:}}") String baseUrl,
            @Value("${briefdrop.ai.conversion.api-key:${briefdrop.ai.api-key:}}") String apiKey,
            @Value("${briefdrop.ai.conversion.model:${briefdrop.ai.model:deepseek-v4.1-flash}}") String model,
            @Value("${briefdrop.ai.conversion.vision-model:${briefdrop.ai.vision-model:qwen3-vl-30b}}") String visionModel,
            @Value("${briefdrop.ai.conversion.ocr-model:dots-ocr}") String ocrModel,
            @Value("${briefdrop.ai.conversion.ocr-path:/ocr}") String ocrPath,
            @Value("${briefdrop.ai.conversion.fallback-ocr-model:gemma-4-31b}") String fallbackOcrModel,
            @Value("${briefdrop.ai.conversion.max-pdf-pages:5}") int maxPdfPages,
            @Value("${briefdrop.ai.conversion.connect-timeout-seconds:10}") int connectTimeoutSeconds,
            @Value("${briefdrop.ai.conversion.ocr-read-timeout-seconds:45}") int ocrReadTimeoutSeconds,
            @Value("${briefdrop.ai.conversion.structuring-read-timeout-seconds:60}") int structuringReadTimeoutSeconds,
            ObjectMapper objectMapper) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.apiKey = apiKey;
        this.model = (model == null || model.isBlank()) ? "deepseek-v4.1-flash" : model;
        this.visionModel = (visionModel == null || visionModel.isBlank()) ? this.model : visionModel;
        this.ocrModel = (ocrModel == null || ocrModel.isBlank()) ? "dots-ocr" : ocrModel;
        this.ocrPath = normalizeOcrPath(ocrPath);
        this.fallbackOcrModel = (fallbackOcrModel == null || fallbackOcrModel.isBlank())
            ? "gemma-4-31b" : fallbackOcrModel;
        this.maxPdfPages = Math.max(1, maxPdfPages);
        this.objectMapper = objectMapper;

        int connectSeconds = Math.max(1, connectTimeoutSeconds);
        SimpleClientHttpRequestFactory ocrRequestFactory = new SimpleClientHttpRequestFactory();
        ocrRequestFactory.setConnectTimeout(Duration.ofSeconds(connectSeconds));
        ocrRequestFactory.setReadTimeout(Duration.ofSeconds(Math.max(1, ocrReadTimeoutSeconds)));
        this.ocrRestClient = RestClient.builder().requestFactory(ocrRequestFactory).build();

        SimpleClientHttpRequestFactory chatRequestFactory = new SimpleClientHttpRequestFactory();
        chatRequestFactory.setConnectTimeout(Duration.ofSeconds(connectSeconds));
        chatRequestFactory.setReadTimeout(Duration.ofSeconds(Math.max(1, structuringReadTimeoutSeconds)));
        this.chatRestClient = RestClient.builder().requestFactory(chatRequestFactory).build();
    }

    @Override
    public AiConversionResponse convert(AiConversionRequest request) {
        requireCredentials();
        long totalStart = System.nanoTime();
        String filename = request.sourceFilename() == null ? "file" : request.sourceFilename();
        String target = request.targetFormat() == null ? "" : request.targetFormat().toLowerCase(Locale.ROOT);
        String extension = extensionOf(filename);
        boolean isPdf = "pdf".equals(extension);
        boolean isImage = List.of("png", "jpg", "jpeg", "webp").contains(extension);

        String sourceText = request.sourceText() == null ? "" : request.sourceText().trim();
        boolean hasBytes = request.inputBytes() != null && request.inputBytes().length > 0;
        List<String> fallbackReasons = new ArrayList<>();
        long ocrMs = 0L;
        String sourcePath = "none";

        // Fast path: a digital PDF with enough local text and no handwriting hint
        // skips OCR completely. Handwriting hints and scanned/short PDFs are OCR'd
        // so the structuring model receives the actual visible content.
        boolean needsOcr = false;
        if (isPdf) {
            if (request.handwritingHint() || sourceText.length() < MIN_USABLE_PDF_TEXT_LENGTH) {
                sourceText = "";
                needsOcr = true;
            } else {
                sourcePath = "digital-pdf-text";
            }
        } else if (isImage) {
            if (request.handwritingHint() || sourceText.isEmpty()) {
                sourceText = "";
                needsOcr = true;
            }
        } else if (!sourceText.isEmpty()) {
            sourcePath = "provided-text";
        }

        if (needsOcr && hasBytes) {
            long ocrStart = System.nanoTime();
            if (isPdf) {
                sourceText = ocrPdf(request.inputBytes(), fallbackReasons);
            } else if (isImage) {
                sourceText = ocrImage(request.inputBytes(), mimeTypeFor(extension), fallbackReasons);
            }
            ocrMs = elapsedMillis(ocrStart);
            sourcePath = sourceText.isBlank() ? "ocr-empty" : "ocr";
        }

        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(message("system", conversionSystemPrompt()));
        String userText = buildUserPrompt(filename, target, sourceText,
            request.customInstruction(), request.handwritingHint());

        long structuringStart = System.nanoTime();
        String raw;
        if (sourceText.isBlank() && isImage && hasBytes) {
            fallbackReasons.add("vision-direct");
            messages.add(messageWithImage(userText, mimeTypeFor(extension), request.inputBytes()));
            raw = chat(visionModel, messages);
        } else {
            messages.add(message("user", userText));
            raw = chat(model, messages);
        }
        long structuringMs = elapsedMillis(structuringStart);
        AiConversionResponse response = parseEnvelope(raw);

        log.info("AI conversion completed format={}->{} sourcePath={} ocrMs={} structuringMs={} totalMs={} fallbacks={}",
            extension, target, sourcePath, ocrMs, structuringMs, elapsedMillis(totalStart),
            fallbackReasons.isEmpty() ? "none" : String.join(",", fallbackReasons));
        return response;
    }

    private long elapsedMillis(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private String conversionSystemPrompt() {
        return "You convert source documents into structured output files. "
            + "Return only raw JSON with no markdown fences or extra explanation. "
            + "Envelope schema: {\"content\": <string or JSON value>, "
            + "\"warnings\": [{\"cell\":\"B2\",\"message\":\"...\"}], \"verifiedCellCount\": 0}. "
            + "For xlsx, content must be a JSON object {\"headers\":[...],\"rows\":[[...]]}; "
            + "use data row 1 as Excel row 2 in warning cell references. "
            + "For docx and txt, content is plain text (docx may use simple markdown headings/bullets). "
            + "For json, content is valid JSON. For svg, content is a complete standalone <svg> document "
            + "without scripts or event handlers.";
    }

    private String buildUserPrompt(String filename, String target, String sourceText,
                                   String customInstruction, boolean handwritingHint) {
        StringBuilder sb = new StringBuilder();
        sb.append("Source file: ").append(filename).append('\n');
        sb.append("Target format: ").append(target).append('\n');
        if (handwritingHint) {
            sb.append("Note: the source contains handwriting; read carefully and flag unclear values.\n");
        }
        if (customInstruction != null && !customInstruction.isBlank()) {
            sb.append("Custom instruction: ").append(customInstruction.trim()).append('\n');
        }
        sb.append("\nExtracted source content:\n");
        sb.append(sourceText.isBlank() ? "(no text could be extracted)" : sourceText);
        return sb.toString();
    }

    private String ocrPdf(byte[] pdfBytes, List<String> fallbackReasons) {
        StringBuilder combined = new StringBuilder();
        try {
            for (byte[] png : PdfSupport.renderPages(pdfBytes, maxPdfPages, OCR_PDF_DPI)) {
                String pageText = ocrImage(png, "image/png", fallbackReasons);
                if (!pageText.isBlank()) {
                    if (combined.length() > 0) {
                        combined.append("\n\n");
                    }
                    combined.append(pageText.trim());
                }
            }
        } catch (IOException e) {
            fallbackReasons.add("pdf-render-failed");
            log.warn("PDF could not be rendered for OCR: {}", e.getClass().getSimpleName());
        }
        return combined.toString();
    }

    private String ocrImage(byte[] imageBytes, String mimeType, List<String> fallbackReasons) {
        String dataUrl = "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(imageBytes);
        try {
            String text = requestOcrEndpoint(dataUrl);
            if (text != null && !text.isBlank()) {
                return text.trim();
            }
            fallbackReasons.add("ocr-endpoint-empty");
        } catch (Exception e) {
            fallbackReasons.add("ocr-endpoint-failed");
            log.warn("dots-ocr /ocr endpoint failed, falling back to {}: {}",
                fallbackOcrModel, e.getClass().getSimpleName());
        }
        try {
            String fallbackText = requestOcrChatFallback(dataUrl);
            if (fallbackText != null && !fallbackText.isBlank()) {
                return fallbackText.trim();
            }
            fallbackReasons.add("ocr-fallback-empty");
            return "";
        } catch (Exception e) {
            fallbackReasons.add("ocr-fallback-failed");
            log.warn("{} OCR fallback failed: {}", fallbackOcrModel, e.getClass().getSimpleName());
            return "";
        }
    }

    /** Primary OCR path: POST baseUrl + ocrPath with the dots-ocr model. */
    private String requestOcrEndpoint(String dataUrl) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", ocrModel);
        payload.put("image", dataUrl);

        String response = postJson(ocrRestClient, baseUrl + ocrPath, payload);
        return extractOcrText(response);
    }

    /** Fallback OCR via OpenAI-compatible chat/completions with a vision model (gemma-4-31b). */
    private String requestOcrChatFallback(String dataUrl) {
        Map<String, Object> imageUrl = new LinkedHashMap<>();
        imageUrl.put("url", dataUrl);
        List<Map<String, Object>> parts = new ArrayList<>();
        parts.add(Map.of("type", "text", "text",
            "Extract all text and tables from this image exactly as they appear. "
                + "Do not add comments, explanations or interpretation. Return plain text only."));
        parts.add(Map.of("type", "image_url", "image_url", imageUrl));
        Map<String, Object> user = new LinkedHashMap<>();
        user.put("role", "user");
        user.put("content", parts);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", fallbackOcrModel);
        payload.put("messages", List.of(user));
        payload.put("temperature", 0);

        String response = postJson(ocrRestClient, baseUrl + "/chat/completions", payload);
        return extractContent(response);
    }

    private String chat(String selectedModel, List<Map<String, Object>> messages) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", selectedModel);
        payload.put("messages", messages);
        payload.put("temperature", 0);

        String response = postJson(chatRestClient, baseUrl + "/chat/completions", payload);
        return extractContent(response);
    }

    /**
     * POSTs JSON and reads the response body as raw bytes so gateways that
     * answer with {@code application/octet-stream} (or a missing/incorrect
     * charset) still work. Non-2xx statuses are translated into the usual
     * Spring HTTP exceptions so callers keep their 409/429 retry behaviour.
     */
    private String postJson(RestClient client, String uri, Map<String, Object> payload) {
        return client.post()
            .uri(uri)
            .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
            .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
            .contentType(MediaType.APPLICATION_JSON)
            .body(payload)
            .exchange((request, response) -> {
                int status = response.getStatusCode().value();
                byte[] bytes = response.getBody().readAllBytes();
                if (status >= 200 && status < 300) {
                    return new String(bytes, StandardCharsets.UTF_8);
                }
                HttpHeaders headers = response.getHeaders();
                String statusText = response.getStatusText();
                if (status >= 400 && status < 500) {
                    throw HttpClientErrorException.create(
                        response.getStatusCode(), statusText, headers, bytes, StandardCharsets.UTF_8);
                }
                if (status >= 500) {
                    throw HttpServerErrorException.create(
                        response.getStatusCode(), statusText, headers, bytes, StandardCharsets.UTF_8);
                }
                return new String(bytes, StandardCharsets.UTF_8);
            });
    }

    private String extractContent(String response) {
        if (response == null) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(response);
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode() || content.isNull()) {
                return "";
            }
            if (content.isArray()) {
                StringBuilder sb = new StringBuilder();
                for (JsonNode part : content) {
                    if (part.has("text")) {
                        sb.append(part.path("text").asText(""));
                    } else if (part.isTextual()) {
                        sb.append(part.asText(""));
                    }
                }
                return sb.toString();
            }
            return content.asText("");
        } catch (IOException e) {
            return response;
        }
    }

    private String extractOcrText(String response) {
        if (response == null) {
            return "";
        }
        try {
            JsonNode root = objectMapper.readTree(response);
            if (root.isTextual()) {
                return root.asText("");
            }
            for (String field : List.of("text", "result", "content")) {
                JsonNode node = root.path(field);
                if (node.isTextual() && !node.asText("").isBlank()) {
                    return node.asText("");
                }
                if (node.isObject()) {
                    String nested = extractContent(node.toString());
                    if (!nested.isBlank()) {
                        return nested;
                    }
                }
            }
            return extractContent(response);
        } catch (IOException e) {
            return response;
        }
    }

    private AiConversionResponse parseEnvelope(String raw) {
        String cleaned = stripCodeFence(raw).trim();
        if (cleaned.isEmpty()) {
            return new AiConversionResponse("", List.of(), 0);
        }
        try {
            JsonNode root = objectMapper.readTree(cleaned);
            if (root.isObject() && root.has("content")) {
                JsonNode contentNode = root.get("content");
                String content;
                if (contentNode.isTextual()) {
                    content = contentNode.asText("");
                } else if (contentNode.isNull() || contentNode.isMissingNode()) {
                    content = "";
                } else {
                    content = objectMapper.writeValueAsString(contentNode);
                }
                List<ConversionWarning> warnings = new ArrayList<>();
                JsonNode warningsNode = root.path("warnings");
                if (warningsNode.isArray()) {
                    for (JsonNode warningNode : warningsNode) {
                        if (warningNode.isTextual()) {
                            warnings.add(new ConversionWarning("", warningNode.asText("")));
                        } else {
                            warnings.add(new ConversionWarning(
                                warningNode.path("cell").asText(""),
                                warningNode.path("message").asText("")));
                        }
                    }
                }
                int verified = root.path("verifiedCellCount").asInt(0);
                return new AiConversionResponse(content, warnings, verified);
            }
        } catch (IOException ignored) {
            // Not an envelope (for example raw SVG or plain text): use as content.
        }
        return new AiConversionResponse(cleaned, List.of(), 0);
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

    private void requireCredentials() {
        if (baseUrl.isBlank() || apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                "AI conversion requires briefdrop.ai.conversion.base-url/api-key (or briefdrop.ai.base-url/api-key).");
        }
    }

    private Map<String, Object> message(String role, String content) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("role", role);
        map.put("content", content);
        return map;
    }

    private Map<String, Object> messageWithImage(String text, String mimeType, byte[] bytes) {
        String dataUrl = "data:" + mimeType + ";base64," + Base64.getEncoder().encodeToString(bytes);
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

    private String extensionOf(String filename) {
        String name = filename == null ? "" : filename.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String mimeTypeFor(String extension) {
        return switch (extension) {
            case "jpg", "jpeg" -> "image/jpeg";
            case "webp" -> "image/webp";
            default -> "image/png";
        };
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

    private static String normalizeOcrPath(String path) {
        if (path == null || path.isBlank()) {
            return "/ocr";
        }
        String trimmed = path.trim();
        return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
    }
}
