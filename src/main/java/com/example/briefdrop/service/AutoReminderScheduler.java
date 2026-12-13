package com.example.briefdrop.service;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Scheduled sweep that nudges clients about projects that are still waiting on
 * content. It is deliberately independent from {@link ChaserAgent}: the agent
 * reacts to AI verification results, while this scheduler sends a friendly
 * "still missing" e-mail on a fixed calendar (Mon/Wed/Fri by default).
 *
 * <p>Spam protection comes from {@code min-interval-hours}: a project that was
 * reminded recently is skipped until enough time has passed.</p>
 */
@Service
public class AutoReminderScheduler {

    private static final Logger log = LoggerFactory.getLogger(AutoReminderScheduler.class);
    private static final DateTimeFormatter DUE_DATE_FORMAT = DateTimeFormatter.ofPattern("dd MMM yyyy");

    private final ProjectRepository projectRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final ProjectSlugService projectSlugService;
    private final EmailService emailService;
    private final String baseUrl;
    private final boolean enabled;
    private final long minIntervalHours;

    public AutoReminderScheduler(ProjectRepository projectRepository,
                                 UploadedFileRepository uploadedFileRepository,
                                 ProjectSlugService projectSlugService,
                                 EmailService emailService,
                                 @Value("${briefdrop.base-url:http://localhost:8080}") String baseUrl,
                                 @Value("${briefdrop.reminders.enabled:true}") boolean enabled,
                                 @Value("${briefdrop.reminders.min-interval-hours:40}") long minIntervalHours) {
        this.projectRepository = projectRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.projectSlugService = projectSlugService;
        this.emailService = emailService;
        this.baseUrl = baseUrl;
        this.enabled = enabled;
        this.minIntervalHours = minIntervalHours;
    }

    /**
     * Cron entry point. Disabled in tests (and optionally in production) through
     * {@code briefdrop.reminders.enabled}.
     */
    @Scheduled(cron = "${briefdrop.reminders.cron:0 0 9 * * MON,WED,FRI}")
    public void scheduledReminderRun() {
        if (!enabled) {
            log.debug("Automatic reminders are disabled; skipping scheduled run");
            return;
        }
        int sent = processDueReminders();
        if (sent > 0) {
            log.info("Automatic reminders sent for {} project(s)", sent);
        }
    }

    /**
     * Sends a reminder for every eligible project. Public so tests and admin
     * tooling can trigger a run without waiting for the cron.
     *
     * @return number of projects that were actually e-mailed
     */
    @Transactional
    public int processDueReminders() {
        List<Project> candidates = projectRepository.findByAutoReminderEnabledTrueOrderByDueDateAsc();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime threshold = now.minusHours(minIntervalHours);
        int sent = 0;

        for (Project project : candidates) {
            try {
                if (!project.isAutoReminderEnabled()) {
                    continue;
                }
                String clientEmail = project.getClientEmail();
                if (clientEmail == null || clientEmail.isBlank()) {
                    continue;
                }
                if ("COMPLETED".equals(project.getStatus())) {
                    continue;
                }
                LocalDateTime lastSent = project.getLastReminderSentAt();
                if (lastSent != null && lastSent.isAfter(threshold)) {
                    // Reminded within the protection window: do not spam the client.
                    continue;
                }

                ItemStats stats = statsFor(project);
                if (stats.outstanding() == 0) {
                    continue;
                }

                projectSlugService.assignSlugIfMissing(project);
                String portalUrl = baseUrl + "/p/" + project.getSlug();
                String subject = "Still waiting on \"" + project.getName() + "\"";
                String html = buildReminderHtml(project, stats, portalUrl);

                emailService.sendHtml(clientEmail, subject, html);

                project.setLastReminderSentAt(now);
                projectRepository.save(project);
                sent++;
            } catch (Exception e) {
                // One broken project must never stop the rest of the sweep.
                log.error("Failed to send automatic reminder for project {}", project.getId(), e);
            }
        }
        return sent;
    }

    /** Counts checklist fields with no submission and fields flagged NEEDS_FIX. */
    private ItemStats statsFor(Project project) {
        if (project.getTemplate() == null || project.getTemplate().getFields() == null) {
            return new ItemStats(0, 0, 0);
        }
        List<FormField> fields = project.getTemplate().getFields();
        List<UploadedFile> submissions = uploadedFileRepository.findByProjectId(project.getId());

        int missing = 0;
        int needsFix = 0;
        for (FormField field : fields) {
            List<UploadedFile> fieldSubmissions = submissions.stream()
                .filter(f -> f.getFormField() != null && field.getId().equals(f.getFormField().getId()))
                .toList();
            List<UploadedFile> withContent = fieldSubmissions.stream()
                .filter(this::hasContent)
                .toList();
            if (withContent.isEmpty()) {
                missing++;
            } else if (withContent.stream().anyMatch(f -> "NEEDS_FIX".equals(f.getAiStatus()))) {
                needsFix++;
            }
        }
        return new ItemStats(fields.size(), missing, needsFix);
    }

    private boolean hasContent(UploadedFile file) {
        boolean hasFile = file.getFilePath() != null && !file.getFilePath().isBlank();
        boolean hasText = file.getTextValue() != null && !file.getTextValue().isBlank();
        return hasFile || hasText;
    }

    private String buildReminderHtml(Project project, ItemStats stats, String portalUrl) {
        String safeName = escapeHtml(project.getName());
        String dueLine = project.getDueDate() != null
            ? "<p style=\"margin:0 0 12px\">Due date: <strong>"
                + project.getDueDate().format(DUE_DATE_FORMAT) + "</strong></p>"
            : "";
        String outstandingLine = stats.outstanding() == 1
            ? "<p style=\"margin:0 0 12px\">1 item is still missing.</p>"
            : "<p style=\"margin:0 0 12px\">" + stats.outstanding() + " items are still missing.</p>";

        return """
            <div style="font-family:system-ui,-apple-system,'Segoe UI',sans-serif;color:#111827;line-height:1.6">
              <p style="margin:0 0 12px">Hi,</p>
              <p style="margin:0 0 12px">A quick nudge about <strong>%s</strong> — we are still waiting on a few details.</p>
              %s
              %s
              <p style="margin:0 0 16px">It only takes a couple of minutes to finish:</p>
              <p style="margin:0 0 16px">
                <a href="%s" style="display:inline-block;background:#0F766E;color:#ffffff;text-decoration:none;padding:10px 18px;border-radius:8px;font-weight:600">
                  Complete the brief
                </a>
              </p>
              <p style="margin:0 0 12px">If you have already sent everything, please ignore this e-mail.</p>
              <p style="margin:0">Thanks a lot!<br>BriefDrop</p>
            </div>
            """.formatted(safeName, dueLine, outstandingLine, portalUrl);
    }

    private String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        return value
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;");
    }

    /** Small immutable summary of the checklist state used for the e-mail copy. */
    private record ItemStats(int total, int missing, int needsFix) {
        int outstanding() {
            return missing + needsFix;
        }
    }
}
