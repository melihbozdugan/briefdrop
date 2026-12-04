package com.example.briefdrop.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * Sends e-mail through the Resend HTTP API.
 */
@Service
@ConditionalOnProperty(name = "briefdrop.mail.provider", havingValue = "resend")
public class ResendEmailService implements EmailService {

    private static final String RESEND_ENDPOINT = "https://api.resend.com/emails";

    private final RestClient restClient;
    private final String from;
    private final String apiKey;

    public ResendEmailService(
            @Value("${briefdrop.mail.from:}") String from,
            @Value("${briefdrop.mail.resend-api-key:}") String apiKey) {
        this.from = from;
        this.apiKey = apiKey;
        this.restClient = RestClient.create();
    }

    @Override
    public void sendHtml(String to, String subject, String htmlBody) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalStateException(
                "briefdrop.mail.provider=resend requires BRIEFDROP_RESEND_API_KEY to be set. "
                    + "Set the environment variable or switch to BRIEFDROP_MAIL_PROVIDER=log.");
        }
        if (from == null || from.isBlank()) {
            throw new IllegalStateException(
                "briefdrop.mail.from must be configured to a verified Resend sender address.");
        }

        Map<String, Object> payload = Map.of(
            "from", from,
            "to", List.of(to),
            "subject", subject,
            "html", htmlBody
        );

        restClient.post()
            .uri(RESEND_ENDPOINT)
            .header("Authorization", "Bearer " + apiKey)
            .contentType(MediaType.APPLICATION_JSON)
            .body(payload)
            .retrieve()
            .toBodilessEntity();
    }
}
