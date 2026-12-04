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
            ---------------------------------""", to, subject, htmlBody);
    }
}
