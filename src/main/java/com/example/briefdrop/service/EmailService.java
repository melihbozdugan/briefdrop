package com.example.briefdrop.service;

/**
 * Abstraction over the transactional e-mail provider.
 */
public interface EmailService {

    /**
     * Send an HTML e-mail.
     *
     * @param to       recipient address
     * @param subject  subject line
     * @param htmlBody HTML body
     */
    void sendHtml(String to, String subject, String htmlBody);
}
