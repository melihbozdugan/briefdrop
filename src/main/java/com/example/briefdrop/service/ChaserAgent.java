package com.example.briefdrop.service;

import com.example.briefdrop.entity.AgentJob;
import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.AgentLogRepository;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sends polite follow-up e-mails to clients about missing or rejected brief items.
 */
@Service
public class ChaserAgent {

    private static final Logger log = LoggerFactory.getLogger(ChaserAgent.class);

    private static final String AGENT_NAME = "CHASER";
    private static final String SENT_ACTION = "CHASE_EMAIL_SENT";
    private static final int MAX_CHASE_EMAILS = 3;
    private static final Duration CHASE_COOLDOWN = Duration.ofHours(24);

    private final ProjectRepository projectRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final AgentLogRepository agentLogRepository;
    private final AgentQueueService agentQueueService;
    private final AiClient aiClient;
    private final EmailService emailService;
    private final String baseUrl;

    public ChaserAgent(ProjectRepository projectRepository,
                       UploadedFileRepository uploadedFileRepository,
                       AgentLogRepository agentLogRepository,
                       AgentQueueService agentQueueService,
                       AiClient aiClient,
                       EmailService emailService,
                       @Value("${briefdrop.base-url:http://localhost:8080}") String baseUrl) {
        this.projectRepository = projectRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.agentLogRepository = agentLogRepository;
        this.agentQueueService = agentQueueService;
        this.aiClient = aiClient;
        this.emailService = emailService;
        this.baseUrl = baseUrl;
    }

    @Scheduled(fixedDelayString = "${briefdrop.agent.chase-poll-ms:3600000}")
    public void schedulePendingChases() {
        List<Project> projects = projectRepository.findByAutoChaseEmailTrueAndStatusNot("COMPLETED");

        for (Project project : projects) {
            try {
                if (!project.isAiEnabled()) {
                    continue;
                }
                if (project.getId() == null
                        || project.getClientEmail() == null
                        || project.getClientEmail().isBlank()) {
                    continue;
                }

                long sentCount = agentLogRepository.countByProjectIdAndAgentNameAndAction(
                        project.getId(), AGENT_NAME, SENT_ACTION);
                if (sentCount >= MAX_CHASE_EMAILS) {
                    continue;
                }

                boolean recentlySent = agentLogRepository
                        .existsByProjectIdAndAgentNameAndActionAndCreatedAtAfter(
                                project.getId(), AGENT_NAME, SENT_ACTION,
                                LocalDateTime.now().minus(CHASE_COOLDOWN));
                if (recentlySent) {
                    continue;
                }

                boolean oldEnough = project.getCreatedAt() != null
                        && !project.getCreatedAt().isAfter(Instant.now().minus(CHASE_COOLDOWN));
                if (!oldEnough) {
                    continue;
                }

                agentQueueService.enqueueChaseClient(project, AiLanguage.SCHEDULED_DEFAULT);
            } catch (Exception e) {
                log.error("Failed to schedule chase for project {}", project.getId(), e);
            }
        }
    }

    public void chase(AgentJob job) {
        if (job == null || job.getProject() == null) {
            return;
        }
        chaseProject(job.getProject(), true, AiLanguage.normalize(job.getLanguage()));
    }

    public boolean chaseProject(Project project, boolean automatic, String language) {
        if (project == null) {
            return false;
        }
        // Fetch-join the template/fields up front; AI generation and SMTP below
        // run without holding a database transaction or connection.
        if (project.getId() != null) {
            project = projectRepository.findByIdWithPackagingContext(project.getId()).orElse(project);
        }
        if (!project.isAiEnabled()) {
            return false;
        }
        String lang = AiLanguage.normalize(language);

        String clientEmail = project.getClientEmail();
        if (clientEmail == null || clientEmail.isBlank()) {
            return false;
        }

        if (automatic) {
            if (!project.isAutoChaseEmail()) {
                return false;
            }
            if ("COMPLETED".equals(project.getStatus())) {
                return false;
            }
            if (project.getId() == null) {
                return false;
            }

            long sentCount = agentLogRepository.countByProjectIdAndAgentNameAndAction(
                    project.getId(), AGENT_NAME, SENT_ACTION);
            if (sentCount >= MAX_CHASE_EMAILS) {
                return false;
            }

            boolean recentlySent = agentLogRepository
                    .existsByProjectIdAndAgentNameAndActionAndCreatedAtAfter(
                            project.getId(), AGENT_NAME, SENT_ACTION,
                            LocalDateTime.now().minus(CHASE_COOLDOWN));
            if (recentlySent) {
                return false;
            }
        }

        List<FormField> fields = project.getTemplate() == null
                ? List.of()
                : project.getTemplate().getFields();
        List<UploadedFile> files = project.getId() == null
                ? List.of()
                : uploadedFileRepository.findByProjectIdWithFormField(project.getId());

        Map<Long, List<UploadedFile>> filesByField = groupFilesByField(files);

        List<String> missingFields = new ArrayList<>();
        List<String> needsFixFields = new ArrayList<>();

        for (FormField field : fields) {
            List<UploadedFile> fieldFiles = filesByField.getOrDefault(field.getId(), List.of());

            if (fieldFiles.isEmpty()) {
                if (field.isRequired()) {
                    missingFields.add(field.getLabel());
                }
                continue;
            }

            for (UploadedFile file : fieldFiles) {
                if ("NEEDS_FIX".equals(file.getAiStatus())) {
                    String detail = field.getLabel();
                    if (file.getAiFeedback() != null && !file.getAiFeedback().isBlank()) {
                        detail = detail + ": " + file.getAiFeedback().trim();
                    }
                    needsFixFields.add(detail);
                    break;
                }
            }
        }

        if (missingFields.isEmpty() && needsFixFields.isEmpty()) {
            return false;
        }

        String message = generateFollowUpMessage(project, missingFields, needsFixFields, lang);
        String portalLink = baseUrl + "/portal/" + project.getMagicToken();
        boolean tr = AiLanguage.isTurkish(lang);

        String html;
        if (tr) {
            html = "<div style=\"font-family:Arial,sans-serif;font-size:14px;color:#222;line-height:1.6\">"
                    + "<p>Merhaba " + escape(project.getClientName() == null ? "" : project.getClientName()) + ",</p>"
                    + "<p>" + escape(message).replace("\r\n", "\n").replace("\r", "\n").replace("\n", "<br>") + "</p>"
                    + "<p>Eksik bilgileri aşağıdaki bağlantıdan kolayca tamamlayabilirsiniz:</p>"
                    + "<p><a href=\"" + escape(portalLink) + "\">" + escape(portalLink) + "</a></p>"
                    + "<p>Teşekkürler,<br>BriefDrop</p>"
                    + "</div>";
        } else {
            html = "<div style=\"font-family:Arial,sans-serif;font-size:14px;color:#222;line-height:1.6\">"
                    + "<p>Hello " + escape(project.getClientName() == null ? "" : project.getClientName()) + ",</p>"
                    + "<p>" + escape(message).replace("\r\n", "\n").replace("\r", "\n").replace("\n", "<br>") + "</p>"
                    + "<p>You can quickly complete the missing information through the link below:</p>"
                    + "<p><a href=\"" + escape(portalLink) + "\">" + escape(portalLink) + "</a></p>"
                    + "<p>Thanks,<br>BriefDrop</p>"
                    + "</div>";
        }

        String projectName = project.getName() == null ? "" : project.getName();
        String subject = tr
                ? "BriefDrop: \"" + projectName + "\" için eksik bilgiler"
                : "BriefDrop: Missing information for \"" + projectName + "\"";
        emailService.sendHtml(clientEmail, subject, html);

        String action = automatic ? SENT_ACTION : "MANUAL_CHASE_SENT";
        String summary = AiLanguage.pick(lang,
                (automatic ? "Otomatik" : "Manuel") + " takip e-postası gönderildi: " + clientEmail
                        + " (eksik: " + missingFields.size() + ", düzeltme: " + needsFixFields.size() + ")",
                (automatic ? "Automatic" : "Manual") + " follow-up e-mail sent: " + clientEmail
                        + " (missing: " + missingFields.size() + ", fixes: " + needsFixFields.size() + ")");
        agentQueueService.log(project, null, AGENT_NAME, action, summary);

        return true;
    }

    private Map<Long, List<UploadedFile>> groupFilesByField(List<UploadedFile> files) {
        Map<Long, List<UploadedFile>> filesByField = new HashMap<>();
        for (UploadedFile file : files) {
            if (file.getFormField() != null && file.getFormField().getId() != null) {
                filesByField.computeIfAbsent(file.getFormField().getId(), key -> new ArrayList<>()).add(file);
            }
        }
        return filesByField;
    }

    private String generateFollowUpMessage(Project project, List<String> missingFields,
                                           List<String> needsFixFields, String language) {
        boolean tr = AiLanguage.isTurkish(language);
        String systemPrompt = tr
                ? "You are BriefDrop's client follow-up assistant. Write a short, polite follow-up "
                        + "e-mail in Turkish. Only mention the listed missing items and items that need correction. "
                        + "Do not invent other requests. Keep it under 120 words, warm and professional, and do not "
                        + "include a greeting signature block."
                : "You are BriefDrop's client follow-up assistant. Write a short, polite follow-up "
                        + "e-mail in English. Only mention the listed missing items and items that need correction. "
                        + "Do not invent other requests. Keep it under 120 words, warm and professional, and do not "
                        + "include a greeting signature block.";

        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("Project: ").append(project.getName() == null ? "" : project.getName()).append('\n');
        userPrompt.append("Client name: ").append(project.getClientName() == null ? "" : project.getClientName()).append('\n');

        userPrompt.append("Missing required fields:\n");
        if (missingFields.isEmpty()) {
            userPrompt.append("- (none)\n");
        } else {
            for (String item : missingFields) {
                userPrompt.append("- ").append(item).append('\n');
            }
        }

        userPrompt.append("Items needing correction:\n");
        if (needsFixFields.isEmpty()) {
            userPrompt.append("- (none)\n");
        } else {
            for (String item : needsFixFields) {
                userPrompt.append("- ").append(item).append('\n');
            }
        }

        try {
            String generated = aiClient.generateText(systemPrompt, userPrompt.toString());
            if (generated != null && !generated.isBlank()) {
                return generated.trim();
            }
        } catch (Exception e) {
            log.warn("AI follow-up message generation failed for project {}: {}", project.getId(), e.getMessage());
        }

        return buildFallbackMessage(project, missingFields, needsFixFields, language);
    }

    private String buildFallbackMessage(Project project, List<String> missingFields,
                                        List<String> needsFixFields, String language) {
        boolean tr = AiLanguage.isTurkish(language);
        StringBuilder message = new StringBuilder();
        message.append(tr ? "Merhaba,\n\n" : "Hello,\n\n");
        message.append(tr
                ? "\"" + (project.getName() == null ? "" : project.getName())
                        + "\" briefinizi tamamlamak için birkaç küçük bilgiye ihtiyacımız var.\n\n"
                : "We need a few small details to complete your \"" + (project.getName() == null ? "" : project.getName())
                        + "\" brief.\n\n");

        if (!missingFields.isEmpty()) {
            message.append(tr ? "Henüz paylaşmadığınız zorunlu alanlar:\n" : "Required fields you have not shared yet:\n");
            for (String item : missingFields) {
                message.append("- ").append(item).append('\n');
            }
            message.append('\n');
        }

        if (!needsFixFields.isEmpty()) {
            message.append(tr ? "Düzeltilmesi gerekenler:\n" : "Items that need correction:\n");
            for (String item : needsFixFields) {
                message.append("- ").append(item).append('\n');
            }
            message.append('\n');
        }

        message.append(tr
                ? "Portal üzerinden birkaç dakikada tamamlayabilirsiniz. Teşekkürler!"
                : "You can complete it in a few minutes through the portal. Thanks!");
        return message.toString();
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
