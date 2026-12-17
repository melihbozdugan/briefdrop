package com.example.briefdrop.config;

import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.UserRepository;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.LocaleResolver;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Resolves the UI language without relying on the HTTP session.
 *
 * <p>Priority: explicit {@code ?lang=} (also persisted to the {@code bd_lang}
 * cookie and the logged-in user's {@code preferredLanguage}) → the logged-in
 * user's saved preference → the {@code bd_lang} cookie → {@code Accept-Language}
 * ({@code tr}/{@code tr-TR} wins when requested first, otherwise {@code en}) →
 * {@code en}.</p>
 */
public class SmartLocaleResolver implements LocaleResolver {

    public static final String LANG_PARAM = "lang";
    public static final String LANG_COOKIE = "bd_lang";
    public static final int COOKIE_MAX_AGE_SECONDS = 31_536_000;

    private static final Locale TURKISH = Locale.forLanguageTag("tr");
    private static final Locale ENGLISH = Locale.ENGLISH;
    private static final String REQUEST_LOCALE_ATTRIBUTE = SmartLocaleResolver.class.getName() + ".LOCALE";

    private final UserRepository userRepository;

    public SmartLocaleResolver(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public Locale resolveLocale(HttpServletRequest request) {
        if (request == null) {
            return ENGLISH;
        }
        Object cached = request.getAttribute(REQUEST_LOCALE_ATTRIBUTE);
        if (cached instanceof Locale locale) {
            return locale;
        }

        Locale resolved = null;

        // 1. Explicit ?lang= wins over everything and is persisted.
        String requested = normalizeLanguage(request.getParameter(LANG_PARAM));
        if (requested != null) {
            resolved = toLocale(requested);
            persistExplicitChoice(request, requested);
        }

        // 2. Logged-in user's saved language (never creates an HttpSession).
        if (resolved == null) {
            String saved = savedLanguageForCurrentUser();
            if (saved != null) {
                resolved = toLocale(saved);
            }
        }

        // 3. bd_lang cookie.
        if (resolved == null) {
            String cookieLanguage = cookieLanguage(request);
            if (cookieLanguage != null) {
                resolved = toLocale(cookieLanguage);
            }
        }

        // 4. Accept-Language header.
        if (resolved == null) {
            resolved = fromAcceptLanguage(request.getHeader(HttpHeaders.ACCEPT_LANGUAGE));
        }

        // 5. Default English.
        if (resolved == null) {
            resolved = ENGLISH;
        }

        request.setAttribute(REQUEST_LOCALE_ATTRIBUTE, resolved);
        return resolved;
    }

    @Override
    public void setLocale(HttpServletRequest request, HttpServletResponse response, Locale locale) {
        String language = normalizeLanguage(locale == null ? null : locale.getLanguage());
        if (request == null) {
            return;
        }
        if (language == null) {
            language = "en";
        }
        request.setAttribute(REQUEST_LOCALE_ATTRIBUTE, toLocale(language));
        persistExplicitChoice(request, language, response);
    }

    /** Returns {@code "en"} or {@code "tr"} for supported inputs, otherwise {@code null}. */
    public static String normalizeLanguage(String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        if (value.isEmpty()) {
            return null;
        }
        int dash = value.indexOf('-');
        String primary = dash >= 0 ? value.substring(0, dash) : value;
        if ("tr".equals(primary)) {
            return "tr";
        }
        if ("en".equals(primary)) {
            return "en";
        }
        return null;
    }

    private Locale toLocale(String language) {
        return "tr".equals(language) ? TURKISH : ENGLISH;
    }

    private void persistExplicitChoice(HttpServletRequest request, String language) {
        persistExplicitChoice(request, language, null);
    }

    private void persistExplicitChoice(HttpServletRequest request, String language,
                                       HttpServletResponse explicitResponse) {
        HttpServletResponse response = explicitResponse;
        if (response == null) {
            response = currentResponse(request);
        }
        if (response != null && !response.isCommitted()) {
            ResponseCookie cookie = ResponseCookie.from(LANG_COOKIE, language)
                .maxAge(Duration.ofSeconds(COOKIE_MAX_AGE_SECONDS))
                .path("/")
                .sameSite("Lax")
                .httpOnly(true)
                .secure(request.isSecure())
                .build();
            response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
        }
        persistForLoggedInUser(language);
    }

    /**
     * The Servlet API has no portable request→response lookup; Spring's
     * RequestContextHolder is populated by DispatcherServlet, but the resolver
     * also runs in tests where only the request is available. In that case the
     * cookie is skipped and the DB preference is still updated.
     */
    private HttpServletResponse currentResponse(HttpServletRequest request) {
        org.springframework.web.context.request.RequestAttributes attributes =
            org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attributes instanceof org.springframework.web.context.request.ServletRequestAttributes servletAttributes) {
            return servletAttributes.getResponse();
        }
        return null;
    }

    private void persistForLoggedInUser(String language) {
        String email = currentUserEmail();
        if (email == null) {
            return;
        }
        try {
            userRepository.findByEmail(email).ifPresent(user -> {
                if (!language.equals(user.getPreferredLanguage())) {
                    user.setPreferredLanguage(language);
                    userRepository.save(user);
                }
            });
        } catch (RuntimeException ignored) {
            // Locale resolution must never break a request if the lookup fails.
        }
    }

    private String savedLanguageForCurrentUser() {
        String email = currentUserEmail();
        if (email == null) {
            return null;
        }
        try {
            return userRepository.findByEmail(email)
                .map(User::getPreferredLanguage)
                .map(SmartLocaleResolver::normalizeLanguage)
                .orElse(null);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String currentUserEmail() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return null;
        }
        String name = authentication.getName();
        if (name == null || name.isBlank() || "anonymousUser".equals(name)) {
            return null;
        }
        return name;
    }

    private String cookieLanguage(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (LANG_COOKIE.equals(cookie.getName())) {
                return normalizeLanguage(cookie.getValue());
            }
        }
        return null;
    }

    private Locale fromAcceptLanguage(String header) {
        if (header == null || header.isBlank()) {
            return ENGLISH;
        }
        List<AcceptLanguageEntry> entries = new ArrayList<>();
        String[] parts = header.split(",");
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            if (part.isEmpty()) {
                continue;
            }
            String tag = part;
            double quality = 1.0;
            int semicolon = part.indexOf(';');
            if (semicolon >= 0) {
                tag = part.substring(0, semicolon).trim();
                String params = part.substring(semicolon + 1);
                for (String param : params.split(";")) {
                    String trimmed = param.trim().toLowerCase(Locale.ROOT);
                    if (trimmed.startsWith("q=")) {
                        try {
                            quality = Double.parseDouble(trimmed.substring(2).trim());
                        } catch (NumberFormatException ignored) {
                            quality = 0.0;
                        }
                    }
                }
            }
            entries.add(new AcceptLanguageEntry(tag, quality, i));
        }
        entries.sort(Comparator
            .comparingDouble((AcceptLanguageEntry entry) -> entry.quality).reversed()
            .thenComparingInt(entry -> entry.order));

        for (AcceptLanguageEntry entry : entries) {
            if (entry.quality <= 0) {
                continue;
            }
            String language = normalizeLanguage(entry.tag);
            if (language != null) {
                return toLocale(language);
            }
        }
        return ENGLISH;
    }

    private record AcceptLanguageEntry(String tag, double quality, int order) {
    }
}
