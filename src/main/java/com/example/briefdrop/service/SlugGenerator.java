package com.example.briefdrop.service;

import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Locale;

/**
 * Produces short, URL-safe project slugs such as {@code atlas-7k2m} or
 * {@code novatech-web-3x9p}.
 *
 * <p>The readable prefix is derived from the project name with Turkish
 * characters transliterated to ASCII, then a random four-character suffix is
 * appended to keep slugs unique across projects.</p>
 */
public final class SlugGenerator {

    /** Maximum length of the readable prefix (the suffix adds 5 more chars). */
    static final int MAX_PREFIX_LENGTH = 24;

    private static final String SUFFIX_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    private static final int SUFFIX_LENGTH = 4;
    private static final SecureRandom RANDOM = new SecureRandom();

    private SlugGenerator() {
    }

    /** Builds a complete candidate slug: prefix + "-" + 4 random characters. */
    public static String generate(String source) {
        return prefix(source) + "-" + randomSuffix();
    }

    /** Builds only the transliterated, dash-separated readable prefix. */
    public static String prefix(String source) {
        String value = source == null ? "" : source;
        // Turkish-aware lowercasing first (I -> ı, İ -> i), then transliterate.
        String lower = value.toLowerCase(new Locale("tr", "TR"))
                .replace('ı', 'i')
                .replace('ğ', 'g')
                .replace('ü', 'u')
                .replace('ş', 's')
                .replace('ö', 'o')
                .replace('ç', 'c');
        // Strip any remaining diacritics (â, é, ...) via Unicode decomposition.
        String ascii = Normalizer.normalize(lower, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+", "")
                .replaceAll("-+$", "");

        if (ascii.length() > MAX_PREFIX_LENGTH) {
            ascii = ascii.substring(0, MAX_PREFIX_LENGTH).replaceAll("-+$", "");
        }
        return ascii.isBlank() ? "brief" : ascii;
    }

    static String randomSuffix() {
        StringBuilder sb = new StringBuilder(SUFFIX_LENGTH);
        for (int i = 0; i < SUFFIX_LENGTH; i++) {
            sb.append(SUFFIX_ALPHABET.charAt(RANDOM.nextInt(SUFFIX_ALPHABET.length())));
        }
        return sb.toString();
    }
}
