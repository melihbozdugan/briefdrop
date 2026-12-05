package com.example.briefdrop.service;

import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Reminder;
import com.example.briefdrop.repository.ReminderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class ReminderService {

    private static final Logger log = LoggerFactory.getLogger(ReminderService.class);
    private final ReminderRepository reminderRepository;
    private final EmailService emailService;
    private final String baseUrl;

    public ReminderService(ReminderRepository reminderRepository,
                           EmailService emailService,
                           @Value("${briefdrop.base-url:http://localhost:8080}") String baseUrl) {
        this.reminderRepository = reminderRepository;
        this.emailService = emailService;
        this.baseUrl = baseUrl;
    }

    public void createReminder(Project project, int intervalHours) {
        Reminder reminder = new Reminder();
        reminder.setProject(project);
        reminder.setIntervalHours(intervalHours);
        reminderRepository.save(reminder);
    }

    // Automatic reminders are handled by ChaserAgent to avoid duplicate follow-up e-mails.
    // @Scheduled(fixedRate = 600000)
    @Transactional
    public void processReminders() {
        List<Reminder> due = reminderRepository.findByActiveTrueAndNextSendAtBefore(Instant.now());
        for (Reminder r : due) {
            try {
                Project p = r.getProject();

                if ("COMPLETED".equals(p.getStatus())) {
                    r.setActive(false);
                    reminderRepository.save(r);
                    continue;
                }

                if (p.getClientEmail() == null || p.getClientEmail().isBlank()) {
                    log.debug("Skipping reminder {} for project {}: no client e-mail on file",
                        r.getId(), p.getName());
                    continue;
                }

                String portalUrl = baseUrl + "/portal/" + p.getMagicToken();
                String subject = "A quick reminder about \"" + p.getName() + "\"";
                String html = buildReminderHtml(p.getName(), portalUrl);

                emailService.sendHtml(p.getClientEmail(), subject, html);

                r.setLastSentAt(Instant.now());
                r.setNextSendAt(Instant.now().plusSeconds(r.getIntervalHours() * 3600L));
                reminderRepository.save(r);
            } catch (Exception e) {
                log.error("Failed to process reminder {}", r.getId(), e);
            }
        }
    }

    private String buildReminderHtml(String projectName, String portalUrl) {
        return """
            <div style="font-family:system-ui,-apple-system,'Segoe UI',sans-serif;color:#111827;line-height:1.6">
              <p>Hi,</p>
              <p>Just a friendly nudge — we are still waiting on a few details for
                 <strong>%s</strong> so we can get started.</p>
              <p>It only takes a couple of minutes:</p>
              <p>
                <a href="%s" style="display:inline-block;background:#4f46e5;color:#ffffff;text-decoration:none;padding:10px 18px;border-radius:8px;font-weight:600">
                  Complete the brief
                </a>
              </p>
              <p>If you have already sent everything, please ignore this e-mail.</p>
              <p>Thanks a lot!<br>BriefDrop</p>
            </div>
            """.formatted(projectName, portalUrl);
    }
}
