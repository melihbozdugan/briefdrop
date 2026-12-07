package com.example.briefdrop.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

import java.io.UnsupportedEncodingException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Sends e-mail through a standard SMTP server (e.g. Gmail) using Spring's
 * {@link JavaMailSender}. Activated only when
 * {@code briefdrop.mail.provider=smtp}.
 */
@Service
@ConditionalOnProperty(name = "briefdrop.mail.provider", havingValue = "smtp")
public class SmtpEmailService implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailService.class);

    private final JavaMailSender mailSender;
    private final String from;

    public SmtpEmailService(
            JavaMailSender mailSender,
            @Value("${briefdrop.mail.from:${spring.mail.username:noreply@briefdrop.io}}") String from) {
        this.mailSender = mailSender;
        this.from = from;
    }

    @Override
    public void sendHtml(String to, String subject, String htmlBody) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(from, "BriefDrop");
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(htmlBody, true);

            mailSender.send(message);
            log.info("E-mail sent via SMTP to {} (subject: {})", to, subject);
        } catch (MessagingException | UnsupportedEncodingException | RuntimeException ex) {
            // Deliberately swallowed: a failed e-mail must not break the calling flow.
            log.error("Failed to send e-mail via SMTP to {} (subject: {}): {}", to, subject, ex.getMessage(), ex);
        }
    }
}
