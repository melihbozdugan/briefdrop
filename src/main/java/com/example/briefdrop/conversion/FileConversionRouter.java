package com.example.briefdrop.conversion;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Central, extensible registry of supported source -> target conversions.
 *
 * <p>Step 2 registers deterministic image and tabular conversions; later steps
 * can add AI-backed targets to the same map without touching callers.</p>
 */
@Component("conversionRouter")
public class FileConversionRouter {

    private static final Map<String, List<TargetFormatOption>> TARGETS = buildTargets();

    private static Map<String, List<TargetFormatOption>> buildTargets() {
        Map<String, List<TargetFormatOption>> map = new LinkedHashMap<>();
        map.put("png", List.of(
            deterministic("jpg"), deterministic("pdf")));
        map.put("jpg", List.of(
            deterministic("png"), deterministic("pdf")));
        map.put("jpeg", List.of(
            deterministic("png"), deterministic("pdf")));
        map.put("webp", List.of(
            deterministic("png"), deterministic("jpg"), deterministic("pdf")));
        map.put("csv", List.of(
            deterministic("xlsx"), deterministic("json")));
        map.put("xlsx", List.of(
            deterministic("csv"), deterministic("json")));
        map.put("json", List.of(
            deterministic("csv"), deterministic("xlsx")));
        return Map.copyOf(map);
    }

    private static TargetFormatOption deterministic(String target) {
        return new TargetFormatOption(target, target.toUpperCase(Locale.ROOT), ConversionMode.DETERMINISTIC);
    }

    /** All target formats offered for the given source filename. */
    public List<TargetFormatOption> getSupportedTargets(String filename) {
        String extension = extensionOf(filename);
        if (extension.isEmpty()) {
            return List.of();
        }
        return TARGETS.getOrDefault(extension, List.of());
    }

    /** True when the source filename has at least one supported conversion. */
    public boolean supportsConversion(String filename) {
        return !getSupportedTargets(filename).isEmpty();
    }

    /** Resolves a requested target format for the source filename, ignoring case and a leading dot. */
    public Optional<TargetFormatOption> resolve(String filename, String targetFormat) {
        if (targetFormat == null || targetFormat.isBlank()) {
            return Optional.empty();
        }
        String wanted = targetFormat.trim().toLowerCase(Locale.ROOT);
        if (wanted.startsWith(".")) {
            wanted = wanted.substring(1);
        }
        for (TargetFormatOption option : getSupportedTargets(filename)) {
            if (option.targetFormat().equals(wanted)) {
                return Optional.of(option);
            }
        }
        return Optional.empty();
    }

    /** Lowercase extension without the dot, or an empty string when absent. */
    public String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        String name = filename.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** Distinct source extensions currently having at least one target. */
    public Set<String> supportedSourceExtensions() {
        return TARGETS.keySet();
    }
}
