package com.example.briefdrop.conversion;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Central, extensible registry of supported source -> target conversions.
 *
 * <p>Deterministic image and tabular conversions run in-memory immediately;
 * AI-backed targets are queued as asynchronous conversion jobs.</p>
 */
@Component("conversionRouter")
public class FileConversionRouter {

    private static final Map<String, List<TargetFormatOption>> TARGETS = buildTargets();

    private static Map<String, List<TargetFormatOption>> buildTargets() {
        Map<String, List<TargetFormatOption>> map = new LinkedHashMap<>();
        map.put("png", targets(
            List.of(deterministic("jpg"), deterministic("pdf")),
            List.of(ai("xlsx"), ai("txt"), ai("svg"))));
        map.put("jpg", targets(
            List.of(deterministic("png"), deterministic("pdf")),
            List.of(ai("xlsx"), ai("txt"), ai("svg"))));
        map.put("jpeg", targets(
            List.of(deterministic("png"), deterministic("pdf")),
            List.of(ai("xlsx"), ai("txt"), ai("svg"))));
        map.put("webp", targets(
            List.of(deterministic("png"), deterministic("jpg"), deterministic("pdf")),
            List.of(ai("xlsx"), ai("txt"), ai("svg"))));
        map.put("csv", List.of(
            deterministic("xlsx"), deterministic("json")));
        map.put("xlsx", List.of(
            deterministic("csv"), deterministic("json")));
        map.put("json", List.of(
            deterministic("csv"), deterministic("xlsx")));
        map.put("pdf", List.of(
            ai("xlsx"), ai("docx"), ai("txt"), ai("json")));
        return Map.copyOf(map);
    }

    private static List<TargetFormatOption> targets(List<TargetFormatOption> deterministic,
                                                    List<TargetFormatOption> ai) {
        List<TargetFormatOption> all = new ArrayList<>(deterministic.size() + ai.size());
        all.addAll(deterministic);
        all.addAll(ai);
        return List.copyOf(all);
    }

    private static TargetFormatOption deterministic(String target) {
        return new TargetFormatOption(target, target.toUpperCase(Locale.ROOT), ConversionMode.DETERMINISTIC);
    }

    private static TargetFormatOption ai(String target) {
        return new TargetFormatOption(target, target.toUpperCase(Locale.ROOT), ConversionMode.AI);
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
