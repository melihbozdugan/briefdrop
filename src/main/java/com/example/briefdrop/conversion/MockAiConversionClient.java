package com.example.briefdrop.conversion;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic offline AI conversion client used with
 * {@code briefdrop.ai.provider=mock} (tests and local development).
 */
@Service
@ConditionalOnProperty(name = "briefdrop.ai.provider", havingValue = "mock", matchIfMissing = true)
public class MockAiConversionClient implements AiConversionClient {

    private final ObjectMapper objectMapper;

    public MockAiConversionClient(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public AiConversionResponse convert(AiConversionRequest request) {
        String filename = request.sourceFilename() == null ? "file" : request.sourceFilename();
        String target = request.targetFormat() == null ? "" : request.targetFormat().toLowerCase(Locale.ROOT);
        String sourceText = extractSourceText(request, filename);
        return switch (target) {
            case "xlsx" -> buildXlsx(filename, sourceText);
            case "docx" -> new AiConversionResponse(buildDocx(filename, sourceText), List.of(), 0);
            case "txt" -> new AiConversionResponse(
                sourceText.isBlank() ? "Converted content for " + filename : sourceText, List.of(), 0);
            case "json" -> new AiConversionResponse(buildJson(filename, target, sourceText), List.of(), 0);
            case "svg" -> new AiConversionResponse(buildSvg(), List.of(), 0);
            default -> throw new IllegalArgumentException("Unsupported AI target: " + target);
        };
    }

    private String extractSourceText(AiConversionRequest request, String filename) {
        if (request.sourceText() != null && !request.sourceText().isBlank()) {
            return request.sourceText().trim();
        }
        if (filename.toLowerCase(Locale.ROOT).endsWith(".pdf")
                && request.inputBytes() != null && request.inputBytes().length > 0) {
            try {
                String text = PdfSupport.extractText(request.inputBytes());
                if (text != null && !text.isBlank()) {
                    return text.trim();
                }
            } catch (IOException ignored) {
                // Fall back to the filename below.
            }
        }
        return "";
    }

    private AiConversionResponse buildXlsx(String filename, String sourceText) {
        List<List<String>> rows = new ArrayList<>();
        if (sourceText.isBlank()) {
            rows.add(List.of("1", filename));
        } else {
            String[] lines = sourceText.split("\\r?\\n");
            int index = 1;
            for (String line : lines) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                rows.add(List.of(String.valueOf(index++), trimmed));
                if (rows.size() >= 200) {
                    break;
                }
            }
            if (rows.isEmpty()) {
                rows.add(List.of("1", filename));
            }
        }
        List<String> headers = List.of("No", "Content");
        Map<String, Object> table = new LinkedHashMap<>();
        table.put("headers", headers);
        table.put("rows", rows);
        try {
            String json = objectMapper.writeValueAsString(table);
            return new AiConversionResponse(json, List.of(), rows.size() * 2);
        } catch (IOException e) {
            throw new IllegalStateException("Mock XLSX output could not be serialized.", e);
        }
    }

    private String buildDocx(String filename, String sourceText) {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(filename).append("\n\n");
        if (!sourceText.isBlank()) {
            sb.append(sourceText);
        } else {
            sb.append("Converted content for ").append(filename).append('.');
        }
        return sb.toString();
    }

    private String buildJson(String filename, String target, String sourceText) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("filename", filename);
        payload.put("targetFormat", target);
        payload.put("content", sourceText.isBlank()
            ? "Converted content for " + filename
            : sourceText);
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (IOException e) {
            throw new IllegalStateException("Mock JSON output could not be serialized.", e);
        }
    }

    private String buildSvg() {
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"240\" height=\"80\" viewBox=\"0 0 240 80\">"
            + "<rect width=\"240\" height=\"80\" rx=\"10\" fill=\"#F0FDFA\"/>"
            + "<text x=\"16\" y=\"46\" font-family=\"Arial, sans-serif\" font-size=\"16\" fill=\"#0F766E\">"
            + "Converted by BriefDrop</text></svg>";
    }
}
