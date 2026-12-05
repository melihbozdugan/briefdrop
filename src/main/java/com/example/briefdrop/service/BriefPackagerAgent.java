package com.example.briefdrop.service;

import com.example.briefdrop.entity.AgentJob;
import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Compiles the submitted brief into an AI-written Executive Brief and notifies the agency owner.
 */
@Service
public class BriefPackagerAgent {

    private static final Logger log = LoggerFactory.getLogger(BriefPackagerAgent.class);

    private static final String SYSTEM_PROMPT = "You are BriefDrop's packaging assistant. Produce a clean, "
            + "bullet-point Executive Brief for the agency in Turkish. Include: project name, client, what was "
            + "delivered, and important notes (AI feedback or missing items). Keep it concise and factual; do not "
            + "invent details.";

    private final ProjectRepository projectRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final AgentQueueService agentQueueService;
    private final AiClient aiClient;
    private final EmailService emailService;
    private final NotificationService notificationService;
    private final String baseUrl;

    public BriefPackagerAgent(ProjectRepository projectRepository,
                              UploadedFileRepository uploadedFileRepository,
                              AgentQueueService agentQueueService,
                              AiClient aiClient,
                              EmailService emailService,
                              NotificationService notificationService,
                              @Value("${briefdrop.base-url:http://localhost:8080}") String baseUrl) {
        this.projectRepository = projectRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.agentQueueService = agentQueueService;
        this.aiClient = aiClient;
        this.emailService = emailService;
        this.notificationService = notificationService;
        this.baseUrl = baseUrl;
    }

    @Transactional
    public void packageBrief(AgentJob job) {
        if (job == null || job.getProject() == null) {
            return;
        }
        packageProject(job.getProject());
    }

    @Transactional
    public String packageProject(Project project) {
        if (project == null) {
            return "";
        }

        List<FormField> fields = project.getTemplate() == null
                ? List.of()
                : project.getTemplate().getFields();
        List<UploadedFile> files = project.getId() == null
                ? List.of()
                : uploadedFileRepository.findByProjectId(project.getId());

        Map<Long, List<UploadedFile>> filesByField = groupFilesByField(files);
        String briefData = compileBriefData(project, fields, filesByField);

        String summary;
        try {
            summary = aiClient.generateText(SYSTEM_PROMPT, briefData);
        } catch (Exception e) {
            log.warn("AI brief generation failed for project {}: {}", project.getId(), e.getMessage());
            summary = null;
        }

        if (summary == null || summary.isBlank()) {
            summary = buildFallbackSummary(project, fields, filesByField);
        }
        summary = summary.trim();

        project.setAiBriefSummary(summary);

        boolean allRequiredApproved = allRequiredFieldsApproved(fields, filesByField);
        if (allRequiredApproved) {
            project.setStatus("COMPLETED");
        }
        projectRepository.save(project);

        agentQueueService.log(project, null, "PACKAGER", "BRIEF_PACKAGED",
                "Ajans için Executive Brief oluşturuldu"
                        + (allRequiredApproved ? " ve proje COMPLETED olarak işaretlendi." : "."));

        notificationService.notify(project.getUser(), project, "BRIEF_READY", "Executive Brief ready",
                "The Executive Brief for \"" + project.getName() + "\" is ready to review.",
                "/app/projects/" + project.getId());

        String ownerEmail = project.getUser() == null ? null : project.getUser().getEmail();
        if (ownerEmail != null && !ownerEmail.isBlank()) {
            sendBriefReadyEmail(project, ownerEmail, summary);
        }

        return summary;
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

    private String compileBriefData(Project project, List<FormField> fields,
                                    Map<Long, List<UploadedFile>> filesByField) {
        StringBuilder data = new StringBuilder();
        data.append("Project: ").append(nullToDash(project.getName())).append('\n');
        data.append("Client: ").append(nullToDash(project.getClientName())).append('\n');
        data.append("Client email: ").append(nullToDash(project.getClientEmail())).append('\n');
        data.append("Current status: ").append(nullToDash(project.getStatus())).append("\n\n");
        data.append("Submitted fields:\n");

        for (FormField field : fields) {
            data.append("- ").append(nullToDash(field.getLabel()))
                    .append(" [").append(nullToDash(field.getFieldType())).append("]")
                    .append(field.isRequired() ? " (required)" : " (optional)")
                    .append('\n');

            List<UploadedFile> fieldFiles = filesByField.getOrDefault(field.getId(), List.of());
            if (fieldFiles.isEmpty()) {
                data.append("  Not submitted.\n");
                continue;
            }

            for (UploadedFile file : fieldFiles) {
                data.append("  Status: ").append(nullToDash(file.getAiStatus())).append('\n');
                if (file.getTextValue() != null && !file.getTextValue().isBlank()) {
                    data.append("  Text: ").append(file.getTextValue().trim()).append('\n');
                }
                if (file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank()) {
                    data.append("  File: ").append(file.getOriginalFilename()).append('\n');
                }
                if (file.getAiFeedback() != null && !file.getAiFeedback().isBlank()) {
                    data.append("  AI note: ").append(file.getAiFeedback().trim()).append('\n');
                }
            }
        }

        return data.toString();
    }

    private boolean allRequiredFieldsApproved(List<FormField> fields,
                                              Map<Long, List<UploadedFile>> filesByField) {
        for (FormField field : fields) {
            if (!field.isRequired()) {
                continue;
            }

            List<UploadedFile> fieldFiles = filesByField.get(field.getId());
            boolean approved = fieldFiles != null
                    && fieldFiles.stream().anyMatch(f -> "APPROVED".equals(f.getAiStatus()));
            if (!approved) {
                return false;
            }
        }
        return true;
    }

    private String buildFallbackSummary(Project project, List<FormField> fields,
                                        Map<Long, List<UploadedFile>> filesByField) {
        StringBuilder summary = new StringBuilder();
        summary.append("Executive Brief: ").append(nullToDash(project.getName())).append('\n');
        summary.append("Müşteri: ").append(nullToDash(project.getClientName())).append('\n');
        summary.append("Durum: ").append(nullToDash(project.getStatus())).append("\n\n");

        summary.append("Teslim edilenler:\n");
        for (FormField field : fields) {
            List<UploadedFile> fieldFiles = filesByField.getOrDefault(field.getId(), List.of());
            if (fieldFiles.isEmpty()) {
                if (field.isRequired()) {
                    summary.append("- ").append(nullToDash(field.getLabel())).append(": henüz gönderilmedi\n");
                }
                continue;
            }

            for (UploadedFile file : fieldFiles) {
                String delivered;
                if (file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank()) {
                    delivered = file.getOriginalFilename();
                } else if (file.getTextValue() != null && !file.getTextValue().isBlank()) {
                    delivered = "metin yanıtı";
                } else {
                    delivered = "içerik";
                }
                summary.append("- ").append(nullToDash(field.getLabel())).append(": ").append(delivered)
                        .append(" (").append(nullToDash(file.getAiStatus())).append(")\n");
            }
        }

        summary.append("\nÖnemli notlar:\n");
        boolean hasNote = false;
        for (FormField field : fields) {
            for (UploadedFile file : filesByField.getOrDefault(field.getId(), List.of())) {
                if (file.getAiFeedback() != null && !file.getAiFeedback().isBlank()) {
                    summary.append("- ").append(nullToDash(field.getLabel())).append(": ")
                            .append(file.getAiFeedback().trim()).append('\n');
                    hasNote = true;
                }
            }
        }
        if (!hasNote) {
            summary.append("- Belirgin bir not yok.\n");
        }

        return summary.toString();
    }

    private void sendBriefReadyEmail(Project project, String ownerEmail, String summary) {
        String link = baseUrl + "/app/projects/" + project.getId();
        String ownerName = project.getUser() == null ? "" : project.getUser().getFullName();

        String html = "<div style=\"font-family:Arial,sans-serif;font-size:14px;color:#222;line-height:1.6\">"
                + "<p>Merhaba " + escape(ownerName) + ",</p>"
                + "<p><strong>" + escape(project.getName()) + "</strong> için Executive Brief hazır.</p>"
                + "<div style=\"padding:12px;background:#f6f7f9;border-radius:6px\">"
                + escape(summary).replace("\r\n", "\n").replace("\r", "\n").replace("\n", "<br>") + "</div>"
                + "<p><a href=\"" + escape(link) + "\">Proje detayını aç</a></p>"
                + "<p>BriefDrop</p>"
                + "</div>";

        emailService.sendHtml(ownerEmail, "Brief Ready: " + project.getName(), html);
    }

    private String nullToDash(String value) {
        return (value == null || value.isBlank()) ? "-" : value;
    }

    private String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
