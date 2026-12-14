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
import com.example.briefdrop.service.StorageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Covers the short portal link, the one-click ZIP download and the share
 * settings endpoint introduced for the share popover.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = ProjectShareFeaturesTest.OWNER_EMAIL, roles = "USER")
class ProjectShareFeaturesTest {

    static final String OWNER_EMAIL = "share-owner@briefdrop.test";
    static final String OTHER_EMAIL = "share-other@briefdrop.test";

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
    private StorageService storageService;

    private Project project;
    private FormField fileField;
    private FormField textField;
    private String slug;

    @BeforeEach
    void seedData() {
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();

        User owner = userRepository.save(new User(OWNER_EMAIL, "{noop}secret", "Share Owner"));
        userRepository.save(new User(OTHER_EMAIL, "{noop}secret", "Other User"));

        Template template = new Template();
        template.setUser(owner);
        template.setName("Share Checklist");
        template.setAdhoc(true);

        fileField = new FormField();
        fileField.setTemplate(template);
        fileField.setLabel("Logo files");
        fileField.setFieldType("FILE");
        fileField.setRequired(true);
        fileField.setSortOrder(0);
        template.getFields().add(fileField);

        textField = new FormField();
        textField.setTemplate(template);
        textField.setLabel("Brand notes");
        textField.setFieldType("TEXT");
        textField.setRequired(false);
        textField.setSortOrder(1);
        template.getFields().add(textField);
        templateRepository.save(template);

        slug = "acme-rebrand-share";
        Project seeded = new Project();
        seeded.setUser(owner);
        seeded.setTemplate(template);
        seeded.setName("Acme Rebrand Share");
        seeded.setStatus("IN_PROGRESS");
        seeded.setSlug(slug);
        project = projectRepository.save(seeded);
    }

    @Test
    void detailRendersPhase5HeaderSharePopoverAndDisabledDownload() throws Exception {
        String html = mockMvc.perform(get("/app/projects/" + project.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-bd-progress")))
                .andExpect(content().string(containsString("h-1.5 w-full rounded-full bg-slate-100")))
                .andExpect(content().string(containsString("bg-emerald-600")))
                .andExpect(content().string(containsString("0/2 items")))
                .andExpect(content().string(containsString("data-bd-share-popover")))
                .andExpect(content().string(containsString("id=\"bd-share-url\"")))
                .andExpect(content().string(containsString("data-bd-share-copy")))
                .andExpect(content().string(containsString("data-bd-reminder-toggle")))
                .andExpect(content().string(containsString("data-bd-due-input")))
                .andExpect(content().string(containsString("data-bd-due-value")))
                .andExpect(content().string(containsString("data-bd-due-clear")))
                .andExpect(content().string(containsString(
                        "/app/projects/" + project.getId() + "/share-settings")))
                .andExpect(content().string(containsString("share-settings")))
                .andExpect(content().string(containsString("target=\"_blank\"")))
                .andExpect(content().string(containsString("rel=\"noopener\"")))
                .andExpect(content().string(containsString("Preview")))
                .andExpect(content().string(containsString("Share")))
                .andExpect(content().string(containsString("Download all")))
                .andExpect(content().string(not(containsString("/app/billing"))))
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("/p/" + slug), "Preview must use the short portal link");

        // Nothing uploaded yet: the ZIP button is disabled rather than a 404 link.
        assertTrue(html.contains("cursor-not-allowed"),
                "Download all must be disabled while the project has no content");
        assertFalse(html.contains("/app/projects/" + project.getId() + "/download-all\""),
                "An empty project must not expose the ZIP link");
    }

    @Test
    void detailEnablesDownloadAllAndShowsProvidedRowsWhenContentExists() throws Exception {
        String storageKey = storeFile("logo-content");
        UploadedFile file = new UploadedFile();
        file.setProject(project);
        file.setFormField(fileField);
        file.setFilePath(storageKey);
        file.setOriginalFilename("logo.png");
        file.setFileSize((long) "logo-content".length());
        file.setAiStatus("APPROVED");
        uploadedFileRepository.save(file);

        UploadedFile answer = new UploadedFile();
        answer.setProject(project);
        answer.setFormField(textField);
        answer.setTextValue("Our brand is warm and friendly.");
        answer.setAiStatus("NEEDS_FIX");
        answer.setAiFeedback("Please add two concrete brand adjectives.");
        uploadedFileRepository.save(answer);

        String html = mockMvc.perform(get("/app/projects/" + project.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString(
                        "/app/projects/" + project.getId() + "/download-all")))
                .andExpect(content().string(containsString("data-bd-download-all")))
                .andExpect(content().string(containsString("logo.png")))
                .andExpect(content().string(containsString("Our brand is warm and friendly.")))
                .andExpect(content().string(containsString("Please add two concrete brand adjectives.")))
                .andExpect(content().string(containsString("is-warning")))
                .andExpect(content().string(containsString("border-amber-300")))
                .andExpect(content().string(containsString("bg-amber-50/40")))
                .andExpect(content().string(containsString("2/2 items")))
                .andExpect(content().string(not(containsString("disabled=\"disabled\""))))
                .andReturn().getResponse().getContentAsString();

        assertFalse(html.contains("Ã"), "Turkish/UTF-8 text must render cleanly");
    }

    @Test
    void shortLinkAndLegacyPortalBothRender() throws Exception {
        mockMvc.perform(get("/p/" + slug))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Acme Rebrand Share")))
                .andExpect(content().string(containsString("action=\"/p/" + slug + "\"")))
                .andExpect(content().string(containsString("Choose File")))
                .andExpect(content().string(containsString("lg:grid-cols-12")))
                .andExpect(content().string(containsString("data-bd-ring")));

        mockMvc.perform(get("/portal/" + project.getMagicToken()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Acme Rebrand Share")))
                .andExpect(content().string(containsString("Choose File")))
                .andExpect(content().string(containsString("AI Check")));

        mockMvc.perform(get("/p/" + slug).param("lang", "tr"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Dosya Seç")))
                .andExpect(content().string(containsString("AI Kontrolü")))
                .andExpect(content().string(containsString("kelime")));
    }

    @Test
    void portalHighlightsNeedsFixRowsAndShowsInlineFeedback() throws Exception {
        UploadedFile answer = new UploadedFile();
        answer.setProject(project);
        answer.setFormField(textField);
        answer.setTextValue("Too short.");
        answer.setAiStatus("NEEDS_FIX");
        answer.setAiFeedback("Please write at least 200 words.");
        uploadedFileRepository.save(answer);

        mockMvc.perform(get("/p/" + slug).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("is-warning")))
                .andExpect(content().string(containsString("Please write at least 200 words.")))
                .andExpect(content().string(containsString("Needs revision")))
                .andExpect(content().string(not(containsString("Ã"))));
    }

    @Test
    void aiStatusEndpointReportsPerFieldStates() throws Exception {
        String storageKey = storeFile("logo-content");
        UploadedFile file = new UploadedFile();
        file.setProject(project);
        file.setFormField(fileField);
        file.setFilePath(storageKey);
        file.setOriginalFilename("logo.png");
        file.setAiStatus("APPROVED");
        uploadedFileRepository.save(file);

        mockMvc.perform(get("/p/" + slug + "/ai-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalFields").value(2))
                .andExpect(jsonPath("$.completedFields").value(1))
                .andExpect(jsonPath("$.items[0].status").value("APPROVED"))
                .andExpect(jsonPath("$.items[1].status").value("AWAITING"));

        mockMvc.perform(get("/portal/" + project.getMagicToken() + "/ai-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingCount").value(0));
    }

    @Test
    void unknownShortLinkShowsInvalidPage() throws Exception {
        mockMvc.perform(get("/p/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Link Expired or Invalid")));
    }

    @Test
    void ownerDownloadsZipWithFilesAndTextAnswers() throws Exception {
        String storageKey = storeFile("logo-content");
        UploadedFile file = new UploadedFile();
        file.setProject(project);
        file.setFormField(fileField);
        file.setFilePath(storageKey);
        file.setOriginalFilename("logo.png");
        file.setFileSize((long) "logo-content".length());
        file.setAiStatus("DISABLED");
        uploadedFileRepository.save(file);

        UploadedFile answer = new UploadedFile();
        answer.setProject(project);
        answer.setFormField(textField);
        answer.setTextValue("Our brand is warm and friendly.");
        answer.setAiStatus("DISABLED");
        uploadedFileRepository.save(answer);

        MvcResult result = mockMvc.perform(get("/app/projects/" + project.getId() + "/download-all"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/zip"))
                .andExpect(header().string("Content-Disposition", containsString(slug + "-files.zip")))
                .andReturn();

        Map<String, String> entries = unzip(result.getResponse().getContentAsByteArray());
        assertEquals("logo-content", entries.get("logo.png"));
        assertNotNull(entries.get("responses.txt"));
        assertTrue(entries.get("responses.txt").contains("Brand notes"));
        assertTrue(entries.get("responses.txt").contains("Our brand is warm and friendly."));
    }

    @Test
    void downloadWithoutContentReturns404() throws Exception {
        mockMvc.perform(get("/app/projects/" + project.getId() + "/download-all"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = OTHER_EMAIL, roles = "USER")
    void nonOwnerCannotDownloadZip() throws Exception {
        String storageKey = storeFile("secret-content");
        UploadedFile file = new UploadedFile();
        file.setProject(project);
        file.setFormField(fileField);
        file.setFilePath(storageKey);
        file.setOriginalFilename("secret.png");
        file.setAiStatus("DISABLED");
        uploadedFileRepository.save(file);

        mockMvc.perform(get("/app/projects/" + project.getId() + "/download-all"))
                .andExpect(status().isNotFound());
    }

    @Test
    void shareSettingsPersistDueDateAndReminderFlag() throws Exception {
        mockMvc.perform(post("/app/projects/" + project.getId() + "/share-settings")
                        .with(csrf())
                        .param("autoReminderEnabled", "true")
                        .param("dueDate", "2027-01-20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value(slug))
                .andExpect(jsonPath("$.shortUrl").value("/p/" + slug))
                .andExpect(jsonPath("$.dueDate").value("2027-01-20"))
                .andExpect(jsonPath("$.autoReminderEnabled").value(true));

        Project updated = projectRepository.findById(project.getId()).orElseThrow();
        assertEquals(LocalDate.of(2027, 1, 20), updated.getDueDate());
        assertTrue(updated.isAutoReminderEnabled());
    }

    @Test
    void blankDueDateClearsExistingDate() throws Exception {
        project.setDueDate(LocalDate.of(2027, 1, 20));
        project.setAutoReminderEnabled(true);
        projectRepository.save(project);

        mockMvc.perform(post("/app/projects/" + project.getId() + "/share-settings")
                        .with(csrf())
                        .param("autoReminderEnabled", "false")
                        .param("dueDate", ""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dueDate").value(nullValue()))
                .andExpect(jsonPath("$.autoReminderEnabled").value(false));

        Project updated = projectRepository.findById(project.getId()).orElseThrow();
        assertNull(updated.getDueDate());
        assertFalse(updated.isAutoReminderEnabled());
    }

    @Test
    void invalidDueDateReturnsBadRequest() throws Exception {
        mockMvc.perform(post("/app/projects/" + project.getId() + "/share-settings")
                        .with(csrf())
                        .param("dueDate", "20-01-2027"))
                .andExpect(status().isBadRequest());

        Project unchanged = projectRepository.findById(project.getId()).orElseThrow();
        assertNull(unchanged.getDueDate());
    }

    @Test
    @WithMockUser(username = OTHER_EMAIL, roles = "USER")
    void nonOwnerCannotChangeShareSettings() throws Exception {
        mockMvc.perform(post("/app/projects/" + project.getId() + "/share-settings")
                        .with(csrf())
                        .param("autoReminderEnabled", "true"))
                .andExpect(status().isNotFound());

        Project unchanged = projectRepository.findById(project.getId()).orElseThrow();
        assertFalse(unchanged.isAutoReminderEnabled());
    }

    private String storeFile(String content) throws IOException {
        MockMultipartFile multipart = new MockMultipartFile(
                "file", "logo.png", "image/png", content.getBytes(StandardCharsets.UTF_8));
        return storageService.store(multipart, "logo.png");
    }

    private Map<String, String> unzip(byte[] bytes) throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return entries;
    }
}
