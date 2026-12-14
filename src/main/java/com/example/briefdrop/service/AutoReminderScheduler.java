package com.example.briefdrop.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Cron entry point for automatic client reminders.
 *
 * <p>The actual sweep lives in {@link ReminderSweepService}. Keeping the
 * scheduled method here and the work in a separate bean avoids the
 * self-invocation trap where a {@code @Transactional} annotation on a method
 * called via {@code this} is silently ignored.</p>
 */
@Service
public class AutoReminderScheduler {

    private static final Logger log = LoggerFactory.getLogger(AutoReminderScheduler.class);

    private final ReminderSweepService reminderSweepService;
    private final boolean enabled;

    public AutoReminderScheduler(ReminderSweepService reminderSweepService,
                                 @Value("${briefdrop.reminders.enabled:true}") boolean enabled) {
        this.reminderSweepService = reminderSweepService;
        this.enabled = enabled;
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
     */
    public int processDueReminders() {
        return reminderSweepService.processDueReminders();
    }
}
