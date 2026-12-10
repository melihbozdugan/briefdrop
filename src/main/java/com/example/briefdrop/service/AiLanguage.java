package com.example.briefdrop.service;

import org.springframework.context.i18n.LocaleContextHolder;

/**
 * Resolves the language used for AI-generated output.
 *
 * <p>AI work runs asynchronously on worker threads where
 * {@link LocaleContextHolder} is not available, so the language is always
 * captured at the trigger point and passed along explicitly (and stored on
 * {@code agent_jobs.language}).</p>
 */
public final class AiLanguage {

    public static final String TURKISH = "tr";
    public static final String ENGLISH = "en";

    /** Fallback for unsupported/unknown codes. */
    public static final String DEFAULT = ENGLISH;

    /**
     * Language for jobs started by a scheduler (no HTTP request / no UI).
     * Keeps the historical default so existing clients are not surprised.
     */
    public static final String SCHEDULED_DEFAULT = TURKISH;

    private AiLanguage() {
    }

    /**
     * Normalizes any language code to one of {@code "tr"} or {@code "en"}.
     * Anything unsupported falls back to English.
     */
    public static String normalize(String code) {
        if (code == null) {
            return DEFAULT;
        }
        String trimmed = code.trim();
        if (trimmed.regionMatches(true, 0, TURKISH, 0, 2)) {
            return TURKISH;
        }
        if (trimmed.regionMatches(true, 0, ENGLISH, 0, 2)) {
            return ENGLISH;
        }
        return DEFAULT;
    }

    /** Captures the current request language, defaulting to English. */
    public static String current() {
        return normalize(LocaleContextHolder.getLocale().getLanguage());
    }

    public static boolean isTurkish(String code) {
        return TURKISH.equals(normalize(code));
    }

    /**
     * Returns the Turkish text when the language is Turkish, otherwise the English one.
     */
    public static String pick(String code, String turkish, String english) {
        return isTurkish(code) ? turkish : english;
    }
}
