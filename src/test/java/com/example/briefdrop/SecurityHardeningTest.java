package com.example.briefdrop;

import com.example.briefdrop.dto.ProjectProgress;
import com.example.briefdrop.entity.AgentJob;
import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.AgentJobRepository;
import com.example.briefdrop.repository.AgentLogRepository;
import com.example.briefdrop.repository.NotificationRepository;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.AgentWorkerService;
import com.example.briefdrop.service.PortalRateLimiter;
import com.example.briefdrop.service.ProjectOverviewService;
import com.example.briefdrop.service.StorageService;
import jakarta.servlet.RequestDispatcher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regression coverage for the security/bug-audit findings: dangerous uploads,
 * public-portal rate limiting, early COMPLETED status, NEEDS_FIX progress,
 * invalid portals, EMAIL fields, e-mail normalisation and worker recovery.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityHardeningTest {

    private static final String OWNER_EMAIL = "security-owner@briefdrop.test";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TemplateRepository templateRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @Autowired
    private AgentJobRepository agentJobRepository;

    @Autowired
    private AgentLogRepository agentLogRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private AgentWorkerService agentWorkerService;

    @Autowired
    private ProjectOverviewService projectOverviewService;

    @Autowired
    private PortalRateLimiter portalRateLimiter;

    @Autowired
    private StorageService storageService;

    private User owner;
    private Template template;
    private Project project;
    private FormField fileField;
    private FormField textField;
    private FormField emailField;

    @BeforeEach
    void seedData() {
        agentLogRepository.deleteAll();
        notificationRepository.deleteAll();
        agentJobRepository.deleteAll();
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();
        portalRateLimiter.clear();

        owner = userRepository.save(new User(OWNER_EMAIL, "{noop}secret", "Security Owner"));

        template = new Template();
        template.setUser(owner);
        template.setName("Security Checklist");
        template.setAdhoc(true);

        fileField = field(template, "Attachment", "FILE", true, 0);
        textField = field(template, "Notes", "TEXT", true, 1);
        emailField = field(template, "Contact e-mail", "EMAIL", false, 2);

        template = templateRepository.save(template);

        Project seeded = new Project();
        seeded.setUser(owner);
        seeded.setTemplate(template);
        seeded.setName("Security Portal");
        seeded.setStatus("PENDING");
        seeded.setSlug("security-portal");
        seeded.setAiEnabled(false);
        project = projectRepository.save(seeded);
    }

    private FormField field(Template parent, String label, String type, boolean required, int order) {
        FormField field = new FormField();
        field.setTemplate(parent);
        field.setLabel(label);
        field.setFieldType(type);
        field.setRequired(required);
        field.setSortOrder(order);
        parent.getFields().add(field);
        return field;
    }

    @Test
    void dangerousHtmlUploadIsRejectedEvenWhenAllowedTypesAreEmpty() throws Exception {
        MockMultipartFile html = new MockMultipartFile(
            "file_" + fileField.getId(), "evil.html", "text/html",
            "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/p/" + project.getSlug())
                .file(html)
                .with(csrf()))
            .andExpect(status().is3xxRedirection());

        assertTrue(uploadedFileRepository.findByProjectId(project.getId()).isEmpty(),
            "Dangerous extensions must never be persisted");
    }

    @Test
    void dangerousMimeTypeIsRejectedForAnInnocuousExtension() throws Exception {
        MockMultipartFile disguised = new MockMultipartFile(
            "file_" + fileField.getId(), "notes.txt", "application/javascript",
            "alert(1)".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/p/" + project.getSlug())
                .file(disguised)
                .with(csrf()))
            .andExpect(status().is3xxRedirection());

        assertTrue(uploadedFileRepository.findByProjectId(project.getId()).isEmpty());
    }

    @Test
    void svgWithScriptAndEventHandlersIsSanitizedInsteadOfRejected() throws Exception {
        String payload = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<!DOCTYPE svg PUBLIC \"-//W3C//DTD SVG 1.1//EN\" "
            + "\"http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd\">\n"
            + "<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" "
            + "onload=\"alert(1)\" width=\"40\" height=\"40\">\n"
            + "  <script>alert('xss')</script>\n"
            + "  <rect width=\"10\" height=\"10\" fill=\"red\" onclick=\"alert(2)\"/>\n"
            + "  <a xlink:href=\"javascript:alert(3)\" href=\"javascript:alert(4)\" "
            + "src=\"vbscript:msgbox(1)\"><rect width=\"5\" height=\"5\"/></a>\n"
            + "  <foreignObject><div xmlns=\"http://www.w3.org/1999/xhtml\">bad</div></foreignObject>\n"
            + "  <iframe src=\"data:text/html,&lt;script&gt;alert(5)&lt;/script&gt;\"></iframe>\n"
            + "</svg>";

        MockMultipartFile svg = new MockMultipartFile(
            "file_" + fileField.getId(), "logo.svg", "image/svg+xml",
            payload.getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/p/" + project.getSlug())
                .file(svg)
                .with(csrf()))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/p/" + project.getSlug() + "?success"));

        List<UploadedFile> saved = uploadedFileRepository.findByProjectId(project.getId());
        assertEquals(1, saved.size(), "Sanitized SVG must be stored");
        UploadedFile stored = saved.get(0);
        assertEquals("logo.svg", stored.getOriginalFilename());
        assertTrue(stored.getFilePath() != null && stored.getFilePath().endsWith(".svg"));

        String sanitized = new String(storageService.loadBytes(stored.getFilePath()), StandardCharsets.UTF_8);
        String lower = sanitized.toLowerCase();
        assertTrue(sanitized.contains("<svg"));
        assertTrue(sanitized.contains("<rect"));
        assertFalse(lower.contains("<script"), "script blocks must be stripped");
        assertFalse(lower.contains("onload"), "event attributes must be stripped");
        assertFalse(lower.contains("onclick"), "event attributes must be stripped");
        assertFalse(lower.contains("javascript:"), "javascript URLs must be stripped");
        assertFalse(lower.contains("vbscript:"), "vbscript URLs must be stripped");
        assertFalse(lower.contains("data:text/html"), "data:text/html URLs must be stripped");
        assertFalse(lower.contains("foreignobject"), "foreignObject blocks must be stripped");
        assertFalse(lower.contains("iframe"), "iframe blocks must be stripped");
        assertFalse(lower.contains("<!doctype"), "DOCTYPE declarations must be stripped");

        mockMvc.perform(get("/p/" + project.getSlug()).param("lang", "en"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("bd-file-badge-indigo")))
            .andExpect(content().string(containsString(">SVG<")));
    }

    @Test
    void invalidSvgIsRejectedAndNotPersisted() throws Exception {
        MockMultipartFile invalid = new MockMultipartFile(
            "file_" + fileField.getId(), "broken.svg", "image/svg+xml",
            "<html><body>not an svg</body></html>".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/p/" + project.getSlug())
                .file(invalid)
                .with(csrf()))
            .andExpect(status().is3xxRedirection());

        assertTrue(uploadedFileRepository.findByProjectId(project.getId()).isEmpty());
    }

    @Test
    void htmlJsAndExeUploadsRemainRejected() throws Exception {
        for (String filename : List.of("page.html", "bundle.js", "setup.exe")) {
            MockMultipartFile file = new MockMultipartFile(
                "file_" + fileField.getId(), filename, "application/octet-stream",
                "dangerous".getBytes(StandardCharsets.UTF_8));

            mockMvc.perform(multipart("/p/" + project.getSlug())
                    .file(file)
                    .with(csrf()))
                .andExpect(status().is3xxRedirection());

            assertTrue(uploadedFileRepository.findByProjectId(project.getId()).isEmpty(),
                filename + " must remain blocked");
        }
    }

    @Test
    void emailFieldValueIsSaved() throws Exception {
        mockMvc.perform(multipart("/p/" + project.getSlug())
                .param("text_" + emailField.getId(), "client@example.com")
                .with(csrf()))
            .andExpect(status().is3xxRedirection());

        List<UploadedFile> saved = uploadedFileRepository.findByProjectId(project.getId());
        assertEquals(1, saved.size());
        assertEquals("client@example.com", saved.get(0).getTextValue());
        assertEquals(emailField.getId(), saved.get(0).getFormField().getId());
    }

    @Test
    void fillingRequiredFieldsDoesNotCompleteTheProjectEarly() throws Exception {
        mockMvc.perform(multipart("/p/" + project.getSlug())
                .param("text_" + textField.getId(), "Here are the notes")
                .with(csrf()))
            .andExpect(status().is3xxRedirection());

        Project updated = projectRepository.findById(project.getId()).orElseThrow();
        assertEquals("IN_PROGRESS", updated.getStatus(),
            "Client submissions must leave the project in the active intermediate state");
    }

    @Test
    void needsFixSubmissionsDoNotCountAsCompletedProgress() {
        UploadedFile needsFix = new UploadedFile();
        needsFix.setProject(project);
        needsFix.setFormField(textField);
        needsFix.setTextValue("Too short");
        needsFix.setAiStatus("NEEDS_FIX");
        uploadedFileRepository.save(needsFix);

        List<ProjectProgress> rows = projectOverviewService.buildRows(owner.getId());
        ProjectProgress row = rows.stream()
            .filter(r -> project.getId().equals(r.getId()))
            .findFirst().orElseThrow();

        assertEquals(0, row.getCompletedItems(), "NEEDS_FIX items must not count as completed");
        assertEquals(0, row.getPercent());
    }

    @Test
    void unknownPortalPostReturns404InsteadOf500() throws Exception {
        mockMvc.perform(multipart("/p/does-not-exist")
                .param("text_1", "hello")
                .with(csrf()))
            .andExpect(status().isNotFound())
            .andExpect(content().string(containsString("Link Expired or Invalid")));
    }

    @Test
    @WithMockUser(username = OWNER_EMAIL)
    void unknownAppRouteRendersBrandedErrorPage() throws Exception {
        // The dispatcher returns 404 for an unmapped /app route...
        mockMvc.perform(get("/app/this-route-does-not-exist"))
            .andExpect(status().isNotFound());

        // ...and the servlet container then dispatches to /error. MockMvc does not
        // perform that second dispatch automatically, so trigger it explicitly.
        mockMvc.perform(get("/error")
                .accept(MediaType.TEXT_HTML)
                .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, 404)
                .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/app/this-route-does-not-exist"))
            .andExpect(status().isNotFound())
            .andExpect(content().string(containsString("Page not found")))
            .andExpect(content().string(not(containsString("Whitelabel Error Page"))))
            .andExpect(content().string(not(containsString("There was an unexpected error"))));
    }

    @Test
    void referrerPolicyHeaderIsSet() throws Exception {
        mockMvc.perform(get("/"))
            .andExpect(status().isOk())
            .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"));
    }

    @Test
    void portalRateLimitBlocksTheTwentyFirstUploadInAMinute() throws Exception {
        for (int i = 0; i < PortalRateLimiter.MAX_REQUESTS_PER_WINDOW; i++) {
            mockMvc.perform(multipart("/p/" + project.getSlug())
                    .param("text_" + textField.getId(), "answer " + i)
                    .with(csrf()))
                .andExpect(status().is3xxRedirection());
        }

        mockMvc.perform(multipart("/p/" + project.getSlug())
                .param("text_" + textField.getId(), "one too many")
                .with(csrf()))
            .andExpect(status().isTooManyRequests());
    }

    @Test
    void registrationNormalisesMixedCaseEmail() throws Exception {
        mockMvc.perform(post("/register")
                .with(csrf())
                .param("fullName", "Mixed Case")
                .param("email", "  MiXeD@Example.COM ")
                .param("password", "longenough"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/login"));

        User created = userRepository.findByEmail("mixed@example.com").orElse(null);
        assertNotNull(created, "Registration must store the email lower-cased and trimmed");
        assertEquals("mixed@example.com", created.getEmail());
        assertNull(userRepository.findByEmail("MiXeD@Example.COM").orElse(null));
    }

    @Test
    void interruptedRunningJobsAreRecoveredOnStartup() {
        AgentJob job = new AgentJob();
        job.setProject(project);
        job.setJobType("VERIFY_FILE");
        job.setStatus("RUNNING");
        job.setAttempts(1);
        job.setMaxAttempts(3);
        job.setNextRunAt(LocalDateTime.now());
        job = agentJobRepository.save(job);

        agentWorkerService.recoverInterruptedJobs();

        AgentJob recovered = agentJobRepository.findById(job.getId()).orElseThrow();
        assertEquals("PENDING", recovered.getStatus());
        assertFalse(recovered.getAttempts() > recovered.getMaxAttempts());
    }
}
