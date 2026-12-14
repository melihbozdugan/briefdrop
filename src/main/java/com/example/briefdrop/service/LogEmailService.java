package com.example.briefdrop.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Development/default e-mail provider: writes the message to the application
 * log instead of actually sending it.
 */
@Service
@ConditionalOnProperty(name = "briefdrop.mail.provider", havingValue = "log", matchIfMissing = true)
public class LogEmailService implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(LogEmailService.class);

    @Override
    public void sendHtml(String to, String subject, String htmlBody) {
        log.info("""
            ----- E-MAIL (log provider) -----
            To      : {}
            Subject : {}
            Body    :
            {}
            ---------------------------------""", to, subject, maskSensitiveLinks(htmlBody));
    }

    /**
     * Portal links carry magic tokens / slugs that grant access to a client's
     * brief. Never write them to the application log in full.
     */
    static String maskSensitiveLinks(String body) {
        if (body == null || body.isBlank()) {
            return body;
        }
        return body
            .replaceAll("(/portal/)[A-Za-z0-9_-]+", "$1***")
            .replaceAll("(/p/)[A-Za-z0-9_-]+", "$1***");
    }
}
