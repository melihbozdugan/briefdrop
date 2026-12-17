package com.example.briefdrop.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.csrf.CsrfToken;

/**
 * Starts the HTTP session and eagerly resolves Spring Security's deferred CSRF
 * token before a public view containing a POST form is rendered.
 *
 * <p>Public pages ship large inline style/script blocks in {@code <head>}, so
 * Tomcat's response buffer can fill and commit the response before Thymeleaf
 * reaches the form. If the CSRF token repository then has to create a session,
 * Tomcat fails with "Cannot create a session after the response has been
 * committed" and the chunked HTML is cut off mid-document. Creating the session
 * and reading the token at the start of the handler guarantees the
 * {@code Set-Cookie} header is emitted before the response is committed.</p>
 */
public final class CsrfSessionHelper {

    private CsrfSessionHelper() {
    }

    public static void ensureSessionAndCsrf(HttpServletRequest request) {
        request.getSession(true);
        Object attribute = request.getAttribute(CsrfToken.class.getName());
        if (attribute == null) {
            attribute = request.getAttribute("_csrf");
        }
        if (attribute instanceof CsrfToken csrfToken) {
            csrfToken.getToken();
        }
    }
}
