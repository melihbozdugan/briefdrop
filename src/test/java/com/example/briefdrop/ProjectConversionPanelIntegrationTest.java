package com.example.briefdrop;

import com.example.briefdrop.conversion.FileConversionWorker;
import com.example.briefdrop.entity.FileConversionJob;
import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Notification;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.FileConversionJobRepository;
import com.example.briefdrop.repository.NotificationRepository;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.StorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = ProjectConversionPanelIntegrationTest.OWNER_EMAIL, roles = "USER")
class ProjectConversionPanelIntegrationTest {

    static final String OWNER_EMAIL = "panel-owner@briefdrop.test";
    static final String OTHER_EMAIL = "panel-other@briefdrop.test";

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
    private FileConversionJobRepository jobRepository;
    @Autowired
    private NotificationRepository notificationRepository;
    @Autowired
    private StorageService storageService;
    @Autowired
    private FileConversionWorker worker;
    @Autowired
    private ObjectMapper objectMapper;

    private User owner;
    private Project project;
    private FormField fileField;

    @BeforeEach
    void seedData() {
        notificationRepository.deleteAll();
        jobRepository.deleteAll();
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();

        owner = userRepository.save(new User(OWNER_EMAIL, "{noop}secret", "Panel Owner"));
        userRepository.save(new User(OTHER_EMAIL, "{noop}secret", "Panel Other"));

        Template template = new Template();
        template.setUser(owner);
        template.setName("Panel Checklist");
        template.setAdhoc(true);

        fileField = new FormField();
        fileField.setTemplate(template);
        fileField.setLabel("Source file");
        fileField.setFieldType("FILE");
        fileField.setRequired(true);
        fileField.setSortOrder(0);
        template.getFields().add(fileField);
        templateRepository.save(template);

        Project seeded = new Project();
        seeded.setUser(owner);
        seeded.setTemplate(template);
        seeded.setName("Panel Project");
        seeded.setStatus("IN_PROGRESS");
        seeded.setSlug("panel-project");
        seeded.setAiEnabled(true);
        project = projectRepository.save(seeded);
    }

    @AfterEach
    void cleanUp() {
        notificationRepository.deleteAll();
        jobRepository.deleteAll();
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();
    }

    private UploadedFile saveUpload(String filename, byte[] bytes) throws Exception {
        String key = storageService.storeBytes(bytes, filename);
        UploadedFile file = new UploadedFile();
        file.setProject(project);
        file.setFormField(fileField);
        file.setFilePath(key);
        file.setOriginalFilename(filename);
        file.setFileSize((long) bytes.length);
        file.setAiStatus("APPROVED");
        return uploadedFileRepository.save(file);
    }

    private FileConversionJob seedJob(UploadedFile file, String status, String target) {
        FileConversionJob job = new FileConversionJob();
        job.setProject(project);
        job.setUser(owner);
        job.setUploadedFile(file);
        job.setSourceFilename(file.getOriginalFilename());
        job.setTargetFormat(target);
        job.setStatus(status);
        return jobRepository.save(job);
    }

    private byte[] digitalPdf(String... lines) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            document.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(font, 12);
                stream.newLineAtOffset(50, 700);
                int y = 0;
                for (String line : lines) {
                    stream.showText(line);
                    y += 18;
                    if (y < lines.length * 18) {
                        stream.newLineAtOffset(0, -18);
                    }
                }
                stream.endText();
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    @Test
    void projectConversionsEndpointListsJobsWithQuotaAndHidesOtherProjects() throws Exception {
        UploadedFile file = saveUpload("source.pdf", "source".getBytes());
        seedJob(file, "PENDING", "xlsx");
        seedJob(file, "DONE", "docx");

        MvcResult result = mockMvc.perform(get("/app/projects/" + project.getId() + "/conversions"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.quotaUsed").value(2))
            .andExpect(jsonPath("$.quotaLimit").value(10))
            .andExpect(jsonPath("$.jobs.length()").value(2))
            .andExpect(jsonPath("$.jobs[0].sourceFilename").value("source.pdf"))
            .andExpect(jsonPath("$.jobs[0].targetFormat").exists())
            .andExpect(jsonPath("$.jobs[0].status").exists())
            .andExpect(jsonPath("$.jobs[0].sourceFormat").value("pdf"))
            .andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        boolean sawDoneDownload = false;
        for (JsonNode job : body.get("jobs")) {
            if ("DONE".equals(job.get("status").asText())) {
                assertEquals("docx", job.get("targetFormat").asText());
                assertEquals("pdf", job.get("sourceFormat").asText());
                assertFalse(job.get("downloadUrl").isNull());
                assertTrue(job.get("downloadUrl").asText().endsWith("/download"));
                sawDoneDownload = true;
            }
        }
        assertTrue(sawDoneDownload, "DONE job must include a download URL");

        mockMvc.perform(get("/app/projects/" + project.getId() + "/conversions")
                .with(user(OTHER_EMAIL).roles("USER")))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void workerMarksJobDoneCreatesNotificationAndLeavesSourceFileUntouched() throws Exception {
        byte[] pdfBytes = digitalPdf("Item 100", "Total 100");
        UploadedFile source = saveUpload("report.pdf", pdfBytes);
        String originalKey = source.getFilePath();
        long originalSize = source.getFileSize();

        FileConversionJob queued = seedJob(source, "PENDING", "xlsx");
        worker.processPendingJobs();

        long deadline = System.currentTimeMillis() + 10_000;
        FileConversionJob finished = null;
        while (System.currentTimeMillis() < deadline) {
            finished = jobRepository.findById(queued.getId()).orElse(null);
            if (finished != null && ("DONE".equals(finished.getStatus()) || "FAILED".equals(finished.getStatus()))) {
                break;
            }
            Thread.sleep(100);
        }
        assertNotNull(finished);
        assertEquals("DONE", finished.getStatus(), "error: " + finished.getErrorMessage());
        assertEquals("report.xlsx", finished.getOutputFilename());

        List<Notification> notifications = notificationRepository.findByUserIdAndReadFalse(owner.getId());
        assertTrue(notifications.stream().anyMatch(n -> "CONVERSION_DONE".equals(n.getType())
                && "File conversion ready".equals(n.getTitle())
                && n.getLinkUrl() != null && n.getLinkUrl().contains("#conversions")),
            "Completion notification must be created");

        UploadedFile reloaded = uploadedFileRepository.findById(source.getId()).orElseThrow();
        assertEquals("report.pdf", reloaded.getOriginalFilename());
        assertEquals(originalKey, reloaded.getFilePath());
        assertEquals(originalSize, reloaded.getFileSize());
        assertTrue(storageService.exists(originalKey), "Source file must remain in storage");
        assertTrue(storageService.loadBytes(originalKey).length == pdfBytes.length,
            "Source file bytes must not be modified or removed");
    }
}
