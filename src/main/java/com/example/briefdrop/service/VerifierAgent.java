package com.example.briefdrop.service;

import com.example.briefdrop.entity.AgentJob;
import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.UploadedFileRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Verifies a single submitted file/text field with the configured AI provider,
 * stores the verdict and notifies the client when a fix is needed.
 */
@Service
public class VerifierAgent {

    private final UploadedFileRepository uploadedFileRepository;
    private final StorageService storageService;
    private final AiClient aiClient;
    private final EmailService emailService;
    private final AgentQueueService agentQueueService;
    private final NotificationService notificationService;
    private final String baseUrl;

    public VerifierAgent(UploadedFileRepository uploadedFileRepository,
                         StorageService storageService,
                         AiClient aiClient,
                         EmailService emailService,
                         AgentQueueService agentQueueService,
                         NotificationService notificationService,
                         @Value("${briefdrop.base-url:http://localhost:8080}") String baseUrl) {
        this.uploadedFileRepository = uploadedFileRepository;
        this.storageService = storageService;
        this.aiClient = aiClient;
        this.emailService = emailService;
        this.agentQueueService = agentQueueService;
        this.notificationService = notificationService;
        this.baseUrl = baseUrl;
    }

    @Transactional
    public void verify(AgentJob job) {
        Long uploadedFileId = job.getUploadedFile() == null ? null : job.getUploadedFile().getId();
        if (uploadedFileId == null) {
            return;
        }

        UploadedFile file = uploadedFileRepository.findById(uploadedFileId).orElse(null);
        if (file == null) {
            return;
        }

        Project project = file.getProject();
        FormField field = file.getFormField();

        byte[] fileBytes = null;
        String mimeType = "application/octet-stream";
        String fileName = file.getOriginalFilename();

        if (file.getFilePath() != null && !file.getFilePath().isBlank()) {
            try {
                fileBytes = storageService.loadBytes(file.getFilePath());
                mimeType = resolveMimeType(fileName);
            } catch (IOException e) {
                mimeType = resolveMimeType(fileName);
            }
        }

        AiVerificationResult result = aiClient.verifySubmission(
                field == null ? null : field.getLabel(),
                field == null ? null : field.getDescription(),
                field == null ? null : field.getFieldType(),
                file.getTextValue(),
                fileName,
                mimeType,
                fileBytes);

        file.setAiStatus(result.status());
        file.setAiFeedback(result.feedback());
        file.setVerifiedAt(LocalDateTime.now());
        uploadedFileRepository.save(file);

        agentQueueService.log(project, file, "VERIFIER", result.status(), result.feedback());

        String fieldLabel = (field != null && field.getLabel() != null && !field.getLabel().isBlank())
                ? field.getLabel().trim()
                : "Submission";
        String shortFeedback = (result.feedback() == null || result.feedback().isBlank())
                ? fieldLabel + " was checked by AI."
                : result.feedback().trim();
        notificationService.notify(project.getUser(), project, result.status(),
                truncate(fieldLabel + " — " + result.status(), 160),
                shortFeedback, "/app/projects/" + project.getId());

        if ("NEEDS_FIX".equals(result.status())) {
            if (project.isAutoChaseEmail() && project.getClientEmail() != null
                    && !project.getClientEmail().isBlank()) {
                sendFixEmail(project, file, result.suggestedEmailMessage(), true);
            } else {
                agentQueueService.log(project, file, "VERIFIER", "AWAITING_APPROVAL",
                        "Düzeltme gerekli ancak otomatik e-posta kapalı veya müşteri e-postası yok. Manuel onay bekleniyor.");
            }
        }

        if ("APPROVED".equals(result.status()) && allRequiredFieldsApproved(project)) {
            agentQueueService.enqueuePackageBrief(project);
        }
    }

    private boolean allRequiredFieldsApproved(Project project) {
        if (project.getTemplate() == null) {
            return false;
        }

        List<UploadedFile> files = uploadedFileRepository.findByProjectId(project.getId());
        for (FormField field : project.getTemplate().getFields()) {
            if (!field.isRequired()) {
                continue;
            }

            boolean approved = files.stream()
                    .anyMatch(f -> f.getFormField() != null
                            && Objects.equals(f.getFormField().getId(), field.getId())
                            && "APPROVED".equals(f.getAiStatus()));
            if (!approved) {
                return false;
            }
        }
        return true;
    }

    public void sendFixEmail(Project project, UploadedFile file, String suggestedMessage, boolean automatic) {
        if (project.getClientEmail() == null || project.getClientEmail().isBlank()) {
            return;
        }

        String portalLink = baseUrl + "/portal/" + project.getMagicToken();
        String fieldLabel = file.getFormField() == null ? "gönderdiğiniz içerik" : file.getFormField().getLabel();
        String feedback = (suggestedMessage == null || suggestedMessage.isBlank())
                ? file.getAiFeedback()
                : suggestedMessage;
        if (feedback == null || feedback.isBlank()) {
            feedback = "Gönderdiğiniz içerikte küçük bir düzeltme gerekiyor.";
        }

        String subject = "BriefDrop: \"" + fieldLabel + "\" için küçük bir düzeltme";
        String body = "<div style=\"font-family:Arial,sans-serif;font-size:14px;color:#222;line-height:1.6\">"
                + "<p>Merhaba " + escape(project.getClientName() == null ? "" : project.getClientName()) + ",</p>"
                + "<p>\"<strong>" + escape(fieldLabel) + "</strong>\" alanını inceledik ve küçük bir düzeltme gerekiyor:</p>"
                + "<p style=\"padding:12px;background:#f6f7f9;border-radius:6px\">" + escape(feedback) + "</p>"
                + "<p>Güncellenmiş içeriği aşağıdaki bağlantı üzerinden kolayca yeniden yükleyebilirsiniz:</p>"
                + "<p><a href=\"" + escape(portalLink) + "\">" + escape(portalLink) + "</a></p>"
                + "<p>Teşekkürler,<br>BriefDrop</p>"
                + "</div>";

        emailService.sendHtml(project.getClientEmail(), subject, body);

        agentQueueService.log(project, file, "VERIFIER",
                automatic ? "AUTO_EMAIL_SENT" : "MANUAL_EMAIL_SENT",
                "Düzeltme e-postası gönderildi: " + project.getClientEmail());
    }

    private String resolveMimeType(String fileName) {
        String name = fileName == null ? "" : fileName.toLowerCase(Locale.ROOT);
        if (name.endsWith(".pdf")) {
            return "application/pdf";
        }
        if (name.endsWith(".png")) {
            return "image/png";
        }
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (name.endsWith(".webp")) {
            return "image/webp";
        }
        return "application/octet-stream";
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        return value.length() > maxLength ? value.substring(0, maxLength) : value;
    }
}
