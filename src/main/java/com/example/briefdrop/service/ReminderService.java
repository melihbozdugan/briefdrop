package com.example.briefdrop.service;

import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Reminder;
import com.example.briefdrop.repository.ReminderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

@Service
public class ReminderService {

    private static final Logger log = LoggerFactory.getLogger(ReminderService.class);
    private final ReminderRepository reminderRepository;

    public ReminderService(ReminderRepository reminderRepository) {
        this.reminderRepository = reminderRepository;
    }

    public void createReminder(Project project, int intervalHours) {
        Reminder reminder = new Reminder();
        reminder.setProject(project);
        reminder.setIntervalHours(intervalHours);
        reminderRepository.save(reminder);
    }

    @Scheduled(fixedRate = 600000)
    public void processReminders() {
        List<Reminder> due = reminderRepository.findByActiveTrueAndNextSendAtBefore(Instant.now());
        for (Reminder r : due) {
            try {
                String email = r.getProject().getUser().getEmail();
                log.info("Reminder: would send email to {} for project {}", email, r.getProject().getName());

                r.setLastSentAt(Instant.now());
                r.setNextSendAt(Instant.now().plusSeconds(r.getIntervalHours() * 3600L));
                reminderRepository.save(r);
            } catch (Exception e) {
                log.error("Failed to process reminder {}", r.getId(), e);
            }
        }
    }
}
