package com.example.briefdrop.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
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
 * OCR helper backed by the EVREN {@code dots-ocr} model over the same
 * OpenAI-compatible chat/completions endpoint used by {@link OpenAiCompatibleAiClient}.
 *
 * <p>Scanned PDFs are rasterised locally with PDFBox and each page is sent as a
 * single image request. Every failure (disabled, missing credentials, timeout,
 * provider error) is swallowed with a WARN log and an empty result so that the
 * surrounding verification job never fails because of OCR.</p>
 */
@Service
public class OcrService {

    private static final Logger log = LoggerFactory.getLogger(OcrService.class);

    /** Keeps OCR text in line with the existing PDF text limit used in verification prompts. */
    public static final int MAX_OCR_CHARS = 8000;

    /** Guard rails against enormous PDF pages exhausting heap during rasterisation. */
    static final long MAX_PAGE_PIXELS = 40_000_000L;
    static final long MAX_PAGE_DIMENSION = 12_000L;

    private static final String OCR_PROMPT =
            "Extract all text and tables from this document image exactly as they appear. "
                    + "Do not add comments, explanations or interpretation. "
                    + "Return plain text or markdown only.";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String provider;
    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final boolean enabled;
    private final int minPdfTextLength;
    private final int maxPdfPages;
    private final int pdfDpi;

    public OcrService(
            @Value("${briefdrop.ai.provider:mock}") String provider,
            @Value("${briefdrop.ai.base-url:}") String baseUrl,
            @Value("${briefdrop.ai.api-key:}") String apiKey,
            @Value("${briefdrop.ai.ocr.enabled:true}") boolean enabled,
            @Value("${briefdrop.ai.ocr.model:dots-ocr}") String model,
            @Value("${briefdrop.ai.ocr.min-pdf-text-length:50}") int minPdfTextLength,
            @Value("${briefdrop.ai.ocr.max-pdf-pages:5}") int maxPdfPages,
            @Value("${briefdrop.ai.ocr.pdf-dpi:150}") int pdfDpi,
            ObjectMapper objectMapper) {
        this.provider = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        this.baseUrl = normalizeBaseUrl(baseUrl);
        this.apiKey = apiKey;
        this.enabled = enabled;
        this.model = (model == null || model.isBlank()) ? "dots-ocr" : model;
        this.minPdfTextLength = Math.max(0, minPdfTextLength);
        this.maxPdfPages = Math.max(1, maxPdfPages);
        this.pdfDpi = Math.max(72, pdfDpi);
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(10));
        requestFactory.setReadTimeout(Duration.ofSeconds(90));
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    public int getMinPdfTextLength() {
        return minPdfTextLength;
    }

    /**
     * True only when OCR can actually run: enabled, an OpenAI-compatible provider
     * is selected and the shared base URL / API key are present.
     */
    public boolean isAvailable() {
        return enabled
                && "openai".equals(provider)
                && !baseUrl.isBlank()
                && apiKey != null && !apiKey.isBlank();
    }

    /**
     * OCRs a single image (JPG/PNG/WEBP). Returns an empty string when OCR is
     * unavailable or the request fails.
     */
    public String extractFromImage(byte[] imageBytes, String mimeType) {
        if (!isAvailable() || imageBytes == null || imageBytes.length == 0) {
            return "";
        }
        String mediaType = (mimeType == null || mimeType.isBlank()) ? "image/png" : mimeType;
        try {
            String text = requestOcr(imageBytes, mediaType);
            return truncate(text);
        } catch (Exception e) {
            // Covers timeouts, connection problems and non-2xx responses alike.
            log.warn("dots-ocr image request failed: {}", e.getMessage());
            return "";
        }
    }

    /**
     * Renders up to {@code maxPdfPages} pages of a PDF at the configured DPI and
     * OCRs each page, joining the results with {@code --- Page N ---} headers.
     */
    public String extractFromPdf(byte[] pdfBytes) {
        if (!isAvailable() || pdfBytes == null || pdfBytes.length == 0) {
            return "";
        }

        StringBuilder combined = new StringBuilder();
        // PDFBox 3 uses a pluggable stream cache; temp-file only keeps large
        // documents off the heap instead of buffering the whole PDF in memory.
        try (PDDocument document = Loader.loadPDF(
                new RandomAccessReadBuffer(pdfBytes),
                MemoryUsageSetting.setupTempFileOnly().streamCache)) {
            PDFRenderer renderer = new PDFRenderer(document);
            int pageCount = Math.min(document.getNumberOfPages(), maxPdfPages);

            for (int page = 0; page < pageCount; page++) {
                byte[] png = renderPage(document, renderer, page);
                if (png == null) {
                    continue;
                }
                String pageText = extractFromImage(png, "image/png");
                if (pageText.isBlank()) {
                    continue;
                }
                if (combined.length() > 0) {
                    combined.append("\n\n");
                }
                combined.append("--- Page ").append(page + 1).append(" ---\n").append(pageText.trim());
                if (combined.length() >= MAX_OCR_CHARS) {
                    break;
                }
            }
        } catch (IOException e) {
            log.warn("Scanned PDF could not be rendered for OCR: {}", e.getMessage());
            return "";
        } catch (Exception e) {
            log.warn("Scanned PDF OCR failed: {}", e.getMessage());
            return "";
        }

        return truncate(combined.toString());
    }

    private byte[] renderPage(PDDocument document, PDFRenderer renderer, int pageIndex) {
        BufferedImage image = null;
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = document.getPage(pageIndex);
            PDRectangle box = page.getCropBox();
            double scale = pdfDpi / 72.0;
            long width = Math.round(box.getWidth() * scale);
            long height = Math.round(box.getHeight() * scale);
            if (width <= 0 || height <= 0
                    || width > MAX_PAGE_DIMENSION || height > MAX_PAGE_DIMENSION
                    || width * height > MAX_PAGE_PIXELS) {
                log.warn("Skipping PDF page {} for OCR: rendered size {}x{} exceeds the safety limit",
                    pageIndex + 1, width, height);
                return null;
            }
            image = renderer.renderImageWithDPI(pageIndex, pdfDpi, ImageType.RGB);
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            log.warn("Failed to render PDF page {} for OCR: {}", pageIndex + 1, e.getMessage());
            return null;
        } finally {
            if (image != null) {
                image.flush();
            }
        }
    }

    private String requestOcr(byte[] imageBytes, String mediaType) {
        String dataUrl = "data:" + mediaType + ";base64," + Base64.getEncoder().encodeToString(imageBytes);

        Map<String, Object> imageUrl = new LinkedHashMap<>();
        imageUrl.put("url", dataUrl);

        List<Map<String, Object>> parts = new ArrayList<>();
        parts.add(Map.of("type", "text", "text", OCR_PROMPT));
        parts.add(Map.of("type", "image_url", "image_url", imageUrl));

        Map<String, Object> userMessage = new LinkedHashMap<>();
        userMessage.put("role", "user");
        userMessage.put("content", parts);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", model);
        payload.put("messages", List.of(userMessage));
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
            log.warn("dots-ocr response could not be parsed: {}", e.getMessage());
            return "";
        }
    }

    private String truncate(String text) {
        if (text == null) {
            return "";
        }
        String trimmed = text.trim();
        return trimmed.length() > MAX_OCR_CHARS ? trimmed.substring(0, MAX_OCR_CHARS) : trimmed;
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
}
