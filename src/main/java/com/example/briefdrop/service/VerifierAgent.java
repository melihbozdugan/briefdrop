package com.example.briefdrop.service;

import com.example.briefdrop.entity.AgentJob;
import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.UploadedFileRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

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

    public void verify(AgentJob job) {
        Long uploadedFileId = job.getUploadedFile() == null ? null : job.getUploadedFile().getId();
        if (uploadedFileId == null) {
            return;
        }

        // Fetch-join the whole context up front. The AI/OCR call below then runs
        // without holding a database transaction or connection.
        UploadedFile file = uploadedFileRepository.findByIdWithVerificationContext(uploadedFileId).orElse(null);
        if (file == null) {
            return;
        }

        Project project = file.getProject();
        FormField field = file.getFormField();
        String language = AiLanguage.normalize(job.getLanguage());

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
                fileBytes,
                language);

        file.setAiStatus(result.status());
        file.setAiFeedback(result.feedback());
        file.setVerifiedAt(LocalDateTime.now());
        uploadedFileRepository.save(file);

        agentQueueService.log(project, file, "VERIFIER", result.status(), result.feedback());

        String fieldLabel = (field != null && field.getLabel() != null && !field.getLabel().isBlank())
                ? field.getLabel().trim()
                : AiLanguage.pick(language, "Gönderim", "Submission");
        String shortFeedback = (result.feedback() == null || result.feedback().isBlank())
                ? AiLanguage.pick(language,
                        fieldLabel + " AI tarafından kontrol edildi.",
                        fieldLabel + " was checked by AI.")
                : result.feedback().trim();
        notificationService.notify(project.getUser(), project, result.status(),
                truncate(fieldLabel + " — " + result.status(), 160),
                shortFeedback, "/app/projects/" + project.getId());

        if ("NEEDS_FIX".equals(result.status())) {
            if (project.isAutoChaseEmail() && project.getClientEmail() != null
                    && !project.getClientEmail().isBlank()) {
                sendFixEmail(project, file, result.suggestedEmailMessage(), true, language);
            } else {
                agentQueueService.log(project, file, "VERIFIER", "AWAITING_APPROVAL",
                        AiLanguage.pick(language,
                                "Düzeltme gerekli ancak otomatik e-posta kapalı veya müşteri e-postası yok. Manuel onay bekleniyor.",
                                "A fix is required but automatic e-mail is off or the client e-mail is missing. Awaiting manual approval."));
            }
        }

        if ("APPROVED".equals(result.status()) && allRequiredFieldsApproved(project)) {
            agentQueueService.enqueuePackageBrief(project, language);
        }
    }

    private boolean allRequiredFieldsApproved(Project project) {
        if (project.getTemplate() == null) {
            return false;
        }

        List<UploadedFile> files = uploadedFileRepository.findByProjectIdWithFormField(project.getId());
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

    public void sendFixEmail(Project project, UploadedFile file, String suggestedMessage,
                             boolean automatic, String language) {
        if (project.getClientEmail() == null || project.getClientEmail().isBlank()) {
            return;
        }

        boolean tr = AiLanguage.isTurkish(language);
        String portalLink = baseUrl + "/portal/" + project.getMagicToken();
        String fieldLabel = file.getFormField() == null
                ? AiLanguage.pick(language, "gönderdiğiniz içerik", "your submission")
                : file.getFormField().getLabel();
        String feedback = (suggestedMessage == null || suggestedMessage.isBlank())
                ? file.getAiFeedback()
                : suggestedMessage;
        if (feedback == null || feedback.isBlank()) {
            feedback = AiLanguage.pick(language,
                    "Gönderdiğiniz içerikte küçük bir düzeltme gerekiyor.",
                    "Your submission needs a small correction.");
        }

        String subject = tr
                ? "BriefDrop: \"" + fieldLabel + "\" için küçük bir düzeltme"
                : "BriefDrop: A small correction is needed for \"" + fieldLabel + "\"";
        String body;
        if (tr) {
            body = "<div style=\"font-family:Arial,sans-serif;font-size:14px;color:#222;line-height:1.6\">"
                    + "<p>Merhaba " + escape(project.getClientName() == null ? "" : project.getClientName()) + ",</p>"
                    + "<p>\"<strong>" + escape(fieldLabel) + "</strong>\" alanını inceledik ve küçük bir düzeltme gerekiyor:</p>"
                    + "<p style=\"padding:12px;background:#f6f7f9;border-radius:6px\">" + escape(feedback) + "</p>"
                    + "<p>Güncellenmiş içeriği aşağıdaki bağlantı üzerinden kolayca yeniden yükleyebilirsiniz:</p>"
                    + "<p><a href=\"" + escape(portalLink) + "\">" + escape(portalLink) + "</a></p>"
                    + "<p>Teşekkürler,<br>BriefDrop</p>"
                    + "</div>";
        } else {
            body = "<div style=\"font-family:Arial,sans-serif;font-size:14px;color:#222;line-height:1.6\">"
                    + "<p>Hello " + escape(project.getClientName() == null ? "" : project.getClientName()) + ",</p>"
                    + "<p>We reviewed your \"<strong>" + escape(fieldLabel) + "</strong>\" field and a small correction is needed:</p>"
                    + "<p style=\"padding:12px;background:#f6f7f9;border-radius:6px\">" + escape(feedback) + "</p>"
                    + "<p>You can easily re-upload the updated content through the link below:</p>"
                    + "<p><a href=\"" + escape(portalLink) + "\">" + escape(portalLink) + "</a></p>"
                    + "<p>Thanks,<br>BriefDrop</p>"
                    + "</div>";
        }

        emailService.sendHtml(project.getClientEmail(), subject, body);

        agentQueueService.log(project, file, "VERIFIER",
                automatic ? "AUTO_EMAIL_SENT" : "MANUAL_EMAIL_SENT",
                AiLanguage.pick(language,
                        "Düzeltme e-postası gönderildi: " + project.getClientEmail(),
                        "Correction e-mail sent: " + project.getClientEmail()));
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
