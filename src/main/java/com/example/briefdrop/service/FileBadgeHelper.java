package com.example.briefdrop.service;

import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;

/**
 * Thymeleaf-accessible helper that maps an uploaded filename to a short file
 * format label and a colour key used by the shared {@code .bd-file-badge-*}
 * styles in {@code fragments/layout.html}.
 */
@Component("fileBadge")
public class FileBadgeHelper {

    private static final Map<String, String> EXTENSION_COLORS = Map.ofEntries(
        Map.entry("pdf", "red"),
        Map.entry("xls", "green"),
        Map.entry("xlsx", "green"),
        Map.entry("csv", "green"),
        Map.entry("doc", "blue"),
        Map.entry("docx", "blue"),
        Map.entry("png", "purple"),
        Map.entry("jpg", "purple"),
        Map.entry("jpeg", "purple"),
        Map.entry("webp", "purple"),
        Map.entry("svg", "indigo"),
        Map.entry("mp3", "orange"),
        Map.entry("wav", "orange"),
        Map.entry("m4a", "orange"),
        Map.entry("mp4", "pink"),
        Map.entry("mov", "pink"),
        Map.entry("zip", "amber"),
        Map.entry("rar", "amber")
    );

    /** Short uppercase badge label, or {@code FILE} for unknown/missing extensions. */
    public String label(String filename) {
        String ext = extension(filename);
        if (ext.isEmpty() || !EXTENSION_COLORS.containsKey(ext)) {
            return "FILE";
        }
        return ext.toUpperCase(Locale.ROOT);
    }

    /** Colour key (red, green, blue, purple, indigo, orange, pink, amber, slate). */
    public String color(String filename) {
        String ext = extension(filename);
        if (ext.isEmpty()) {
            return "slate";
        }
        return EXTENSION_COLORS.getOrDefault(ext, "slate");
    }

    /** Complete CSS class list for a file badge. */
    public String badgeClass(String filename) {
        return "bd-file-badge bd-file-badge-" + color(filename);
    }

    private String extension(String filename) {
        if (filename == null) {
            return "";
        }
        String trimmed = filename.trim();
        int dot = trimmed.lastIndexOf('.');
        if (dot < 0 || dot == trimmed.length() - 1) {
            return "";
        }
        return trimmed.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
