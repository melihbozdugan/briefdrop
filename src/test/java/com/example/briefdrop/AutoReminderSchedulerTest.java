package com.example.briefdrop;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.AutoReminderScheduler;
import com.example.briefdrop.service.EmailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Covers the scheduled automatic-reminder sweep: eligibility rules, spam
 * protection and the persisted {@code lastReminderSentAt} marker.
 */
@SpringBootTest
@ActiveProfiles("test")
class AutoReminderSchedulerTest {

    private static final String CLIENT_EMAIL = "client@reminder.test";

    @Autowired
    private AutoReminderScheduler scheduler;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TemplateRepository templateRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @MockitoBean
    private EmailService emailService;

    private User owner;
    private Template template;

    @BeforeEach
    void seedData() {
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();
        reset(emailService);

        owner = userRepository.save(new User("reminder-owner@briefdrop.test", "{noop}secret", "Reminder Owner"));

        template = new Template();
        template.setUser(owner);
        template.setName("Reminder Checklist");
        template.setAdhoc(true);

        FormField logo = new FormField();
        logo.setTemplate(template);
        logo.setLabel("Logo files");
        logo.setFieldType("FILE");
        logo.setRequired(true);
        logo.setSortOrder(0);
        template.getFields().add(logo);

        FormField notes = new FormField();
        notes.setTemplate(template);
        notes.setLabel("Brand notes");
        notes.setFieldType("TEXT");
        notes.setRequired(false);
        notes.setSortOrder(1);
        template.getFields().add(notes);
        templateRepository.save(template);
    }

    @Test
    void sendsReminderToEligibleProjectAndStampsLastSent() {
        Project project = newProject("Website refresh", "website-refresh", "IN_PROGRESS");
        project.setClientEmail(CLIENT_EMAIL);
        project.setAutoReminderEnabled(true);
        project.setDueDate(LocalDate.of(2027, 3, 15));
        projectRepository.save(project);

        int sent = scheduler.processDueReminders();

        assertEquals(1, sent, "Exactly one eligible project should be reminded");
        verify(emailService, times(1)).sendHtml(eq(CLIENT_EMAIL), anyString(), anyString());

        Project reloaded = projectRepository.findById(project.getId()).orElseThrow();
        assertNotNull(reloaded.getLastReminderSentAt(), "lastReminderSentAt must be persisted after sending");
        assertNotNull(reloaded.getSlug(), "The short portal link requires a slug");
    }

    @Test
    void reminderEmailContainsProjectDueDateMissingCountAndShortLink() {
        Project project = newProject("Brand sprint", "brand-sprint", "IN_PROGRESS");
        project.setClientEmail(CLIENT_EMAIL);
        project.setAutoReminderEnabled(true);
        project.setDueDate(LocalDate.of(2027, 3, 15));
        projectRepository.save(project);

        scheduler.processDueReminders();

        org.mockito.ArgumentCaptor<String> body = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<String> subject = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(emailService).sendHtml(eq(CLIENT_EMAIL), subject.capture(), body.capture());

        String html = body.getValue();
        assertTrue(subject.getValue().contains("Brand sprint"), "Subject must name the project");
        assertTrue(html.contains("Brand sprint"), "Body must name the project");
        assertTrue(html.contains("15 Mar 2027"), "Body must include the due date");
        assertTrue(html.contains("2 items are still missing"), "Body must include the missing item count");
        assertTrue(html.contains("/p/" + project.getSlug()), "Body must link to the short portal URL");
    }

    @Test
    void skipsCompletedAndFullyProvidedProjects() {
        Project completed = newProject("Completed project", "completed-project", "COMPLETED");
        completed.setClientEmail(CLIENT_EMAIL);
        completed.setAutoReminderEnabled(true);
        projectRepository.save(completed);

        Project allProvided = newProject("Waiting for review", "waiting-review", "IN_PROGRESS");
        allProvided.setClientEmail(CLIENT_EMAIL);
        allProvided.setAutoReminderEnabled(true);
        projectRepository.save(allProvided);

        List<FormField> fields = template.getFields();
        for (FormField field : fields) {
            UploadedFile submission = new UploadedFile();
            submission.setProject(allProvided);
            submission.setFormField(field);
            if ("FILE".equals(field.getFieldType())) {
                submission.setFilePath("somewhere/logo.png");
                submission.setOriginalFilename("logo.png");
            } else {
                submission.setTextValue("All the brand notes the client could ever need.");
            }
            submission.setAiStatus("APPROVED");
            uploadedFileRepository.save(submission);
        }

        int sent = scheduler.processDueReminders();

        assertEquals(0, sent, "Completed or fully provided projects must not be reminded");
        verify(emailService, never()).sendHtml(eq(CLIENT_EMAIL), anyString(), anyString());

        Project reloadedCompleted = projectRepository.findById(completed.getId()).orElseThrow();
        assertNull(reloadedCompleted.getLastReminderSentAt());
        Project reloadedProvided = projectRepository.findById(allProvided.getId()).orElseThrow();
        assertNull(reloadedProvided.getLastReminderSentAt());
    }

    @Test
    void skipsProjectRemindedWithinTheMinimumInterval() {
        Project recent = newProject("Recently reminded", "recently-reminded", "IN_PROGRESS");
        recent.setClientEmail(CLIENT_EMAIL);
        recent.setAutoReminderEnabled(true);
        recent.setLastReminderSentAt(LocalDateTime.now().minusHours(2));
        projectRepository.save(recent);

        int sent = scheduler.processDueReminders();

        assertEquals(0, sent, "The 40 hour spam-protection window must skip recent reminders");
        verify(emailService, never()).sendHtml(eq(CLIENT_EMAIL), anyString(), anyString());

        Project reloaded = projectRepository.findById(recent.getId()).orElseThrow();
        assertTrue(reloaded.getLastReminderSentAt().isBefore(LocalDateTime.now().minusHours(1)),
                "A skipped project must keep its original timestamp");
    }

    @Test
    void skipsProjectsWithoutConsentOrClientEmail() {
        Project disabled = newProject("Reminders paused", "reminders-paused", "IN_PROGRESS");
        disabled.setClientEmail(CLIENT_EMAIL);
        disabled.setAutoReminderEnabled(false);
        projectRepository.save(disabled);

        Project noEmail = newProject("No client email", "no-client-email", "IN_PROGRESS");
        noEmail.setAutoReminderEnabled(true);
        noEmail.setClientEmail(null);
        projectRepository.save(noEmail);

        Project blankEmail = newProject("Blank client email", "blank-client-email", "IN_PROGRESS");
        blankEmail.setAutoReminderEnabled(true);
        blankEmail.setClientEmail("   ");
        projectRepository.save(blankEmail);

        int sent = scheduler.processDueReminders();

        assertEquals(0, sent, "Projects without consent or a client address must be skipped");
        verify(emailService, never()).sendHtml(anyString(), anyString(), anyString());
    }

    @Test
    void continuesWithOtherProjectsWhenOneSendThrows() {
        Project broken = newProject("Broken project", "broken-project", "IN_PROGRESS");
        broken.setClientEmail("broken@reminder.test");
        broken.setAutoReminderEnabled(true);
        projectRepository.save(broken);

        Project healthy = newProject("Healthy project", "healthy-project", "IN_PROGRESS");
        healthy.setClientEmail(CLIENT_EMAIL);
        healthy.setAutoReminderEnabled(true);
        projectRepository.save(healthy);

        org.mockito.Mockito.doThrow(new IllegalStateException("SMTP down"))
                .when(emailService).sendHtml(eq("broken@reminder.test"), anyString(), anyString());

        int sent = scheduler.processDueReminders();

        assertEquals(1, sent, "A failing project must not stop the sweep");
        verify(emailService).sendHtml(eq(CLIENT_EMAIL), anyString(), anyString());

        Project reloadedBroken = projectRepository.findById(broken.getId()).orElseThrow();
        assertNull(reloadedBroken.getLastReminderSentAt(), "A failed send must not stamp the timestamp");
        Project reloadedHealthy = projectRepository.findById(healthy.getId()).orElseThrow();
        assertNotNull(reloadedHealthy.getLastReminderSentAt());
    }

    private Project newProject(String name, String slug, String status) {
        Project project = new Project();
        project.setUser(owner);
        project.setTemplate(template);
        project.setName(name);
        project.setSlug(slug);
        project.setStatus(status);
        return project;
    }
}
