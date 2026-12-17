package com.example.briefdrop;

import com.example.briefdrop.conversion.FileConversionWorker;
import com.example.briefdrop.entity.FileConversionJob;
import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.FileConversionJobRepository;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.ProjectDeletionService;
import com.example.briefdrop.service.StorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = FileConversionAiIntegrationTest.OWNER_EMAIL, roles = "USER")
class FileConversionAiIntegrationTest {

    static final String OWNER_EMAIL = "ai-convert-owner@briefdrop.test";
    static final String OTHER_EMAIL = "ai-convert-other@briefdrop.test";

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
    private com.example.briefdrop.repository.NotificationRepository notificationRepository;
    @Autowired
    private StorageService storageService;
    @Autowired
    private ProjectDeletionService projectDeletionService;
    @Autowired
    private FileConversionWorker worker;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Value("${briefdrop.ai.conversion.max-pdf-pages:5}")
    private int maxPdfPages;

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

        owner = userRepository.save(new User(OWNER_EMAIL, "{noop}secret", "AI Convert Owner"));
        userRepository.save(new User(OTHER_EMAIL, "{noop}secret", "Other User"));

        Template template = new Template();
        template.setUser(owner);
        template.setName("AI Convert Checklist");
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
        seeded.setName("AI Convert Project");
        seeded.setStatus("IN_PROGRESS");
        seeded.setSlug("ai-convert-project");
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

    private UploadedFile saveUpload(String filename, String contentType, byte[] bytes) throws Exception {
        MockMultipartFile multipart = new MockMultipartFile("file", filename, contentType, bytes);
        String key = storageService.store(multipart, filename);
        UploadedFile file = new UploadedFile();
        file.setProject(project);
        file.setFormField(fileField);
        file.setFilePath(key);
        file.setOriginalFilename(filename);
        file.setFileSize((long) bytes.length);
        file.setAiStatus("APPROVED");
        return uploadedFileRepository.save(file);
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
                for (String line : lines) {
                    stream.showText(line);
                    stream.newLineAtOffset(0, -16);
                }
                stream.endText();
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    private byte[] multiPagePdf(int pages) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int i = 0; i < pages; i++) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(font, 12);
                    stream.newLineAtOffset(50, 700);
                    stream.showText("Page " + (i + 1));
                    stream.endText();
                }
            }
            document.save(out);
            return out.toByteArray();
        }
    }

    private FileConversionJob awaitFinished(Long jobId) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            FileConversionJob job = jobRepository.findById(jobId).orElse(null);
            if (job != null && ("DONE".equals(job.getStatus()) || "FAILED".equals(job.getStatus()))) {
                return job;
            }
            Thread.sleep(100);
        }
        return jobRepository.findById(jobId).orElse(null);
    }

    private FileConversionJob seedJob(String status, LocalDateTime createdAt) {
        UploadedFile file = uploadedFileRepository.findByProjectIdWithFormField(project.getId()).stream()
            .findFirst().orElse(null);
        FileConversionJob job = new FileConversionJob();
        job.setProject(project);
        job.setUser(owner);
        job.setUploadedFile(file);
        job.setSourceFilename(file == null ? "report.pdf" : file.getOriginalFilename());
        job.setTargetFormat("xlsx");
        job.setStatus(status);
        job.setCreatedAt(createdAt);
        return jobRepository.save(job);
    }

    @Test
    void aiPdfToXlsxReturns202ThenWorkerCompletesAndDownloadReturnsValidXlsx() throws Exception {
        byte[] pdf = digitalPdf("Item 100", "Total 100");
        UploadedFile file = saveUpload("report.pdf", "application/pdf", pdf);

        MvcResult accepted = mockMvc.perform(post("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/convert")
                .param("targetFormat", "xlsx")
                .param("customInstruction", "Keep the totals row")
                .with(csrf()))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.jobId").exists())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.quotaUsed").value(1))
            .andExpect(jsonPath("$.quotaLimit").value(10))
            .andReturn();

        JsonNode body = objectMapper.readTree(accepted.getResponse().getContentAsString());
        long jobId = body.get("jobId").asLong();

        worker.processPendingJobs();
        FileConversionJob finished = awaitFinished(jobId);
        assertNotNull(finished);
        assertEquals("DONE", finished.getStatus(), "error: " + finished.getErrorMessage());
        assertNotNull(finished.getOutputStorageKey());
        assertEquals("report.xlsx", finished.getOutputFilename());

        mockMvc.perform(get("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/conversions/" + jobId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DONE"))
            .andExpect(jsonPath("$.downloadUrl").exists())
            .andExpect(jsonPath("$.outputFilename").value("report.xlsx"))
            .andExpect(jsonPath("$.quotaUsed").value(1))
            .andExpect(jsonPath("$.quotaLimit").value(10));

        MvcResult download = mockMvc.perform(get("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/conversions/" + jobId + "/download"))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"report.xlsx\""))
            .andExpect(header().string("X-Converted-Filename", "report.xlsx"))
            .andReturn();

        try (XSSFWorkbook workbook = new XSSFWorkbook(
                new ByteArrayInputStream(download.getResponse().getContentAsByteArray()))) {
            assertEquals("No", workbook.getSheetAt(0).getRow(0).getCell(0).getStringCellValue());
            assertNotNull(workbook.getSheet("Kontrol Notları"));
        }
    }

    @Test
    void quotaExceededReturns429AndFailedJobsDoNotCount() throws Exception {
        UploadedFile file = saveUpload("report.pdf", "application/pdf", digitalPdf("Item 100"));
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < 10; i++) {
            seedJob("DONE", now);
        }

        mockMvc.perform(post("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/convert")
                .param("targetFormat", "xlsx")
                .with(csrf()))
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.error").exists());

        // A FAILED job must not consume quota: converting one DONE row to FAILED frees a slot.
        FileConversionJob first = jobRepository.findByProjectIdOrderByCreatedAtDesc(project.getId()).get(0);
        first.setStatus("FAILED");
        jobRepository.save(first);

        mockMvc.perform(post("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/convert")
                .param("targetFormat", "xlsx")
                .with(csrf()))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.jobId").exists());
    }

    @Test
    void pdfOverMaxPagesReturns400() throws Exception {
        UploadedFile file = saveUpload("big.pdf", "application/pdf", multiPagePdf(maxPdfPages + 1));

        mockMvc.perform(post("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/convert")
                .param("targetFormat", "xlsx")
                .with(csrf()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").exists());
    }

    @Test
    @WithMockUser(username = OTHER_EMAIL, roles = "USER")
    void otherUserCannotReadStatusOrDownloadJobReturns404() throws Exception {
        UploadedFile file = saveUpload("report.pdf", "application/pdf", digitalPdf("Item 100"));
        FileConversionJob job = seedJob("DONE", LocalDateTime.now());
        assertNotNull(job.getId());

        mockMvc.perform(get("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/conversions/" + job.getId()))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error").exists());

        mockMvc.perform(get("/app/projects/" + project.getId()
                + "/files/" + file.getId() + "/conversions/" + job.getId() + "/download"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void deletingProjectRemovesConversionJobsAndStoredOutput() throws Exception {
        UploadedFile file = saveUpload("report.pdf", "application/pdf", digitalPdf("Item 100"));
        String outputKey = storageService.storeBytes("output".getBytes(), "report.xlsx");
        assertTrue(storageService.exists(outputKey));

        FileConversionJob job = seedJob("DONE", LocalDateTime.now());
        job.setOutputStorageKey(outputKey);
        job.setOutputFilename("report.xlsx");
        jobRepository.save(job);

        boolean deleted = projectDeletionService.deleteOwnedProject(project.getId(), owner.getId());
        assertTrue(deleted);

        assertFalse(jobRepository.findById(job.getId()).isPresent());
        assertFalse(storageService.exists(outputKey), "Stored conversion output should be deleted");
    }

    @Test
    void detailShowsQuotaAndCompletedConversionBadge() throws Exception {
        UploadedFile file = saveUpload("report.pdf", "application/pdf", digitalPdf("Item 100"));
        String outputKey = storageService.storeBytes("output".getBytes(), "report.xlsx");
        FileConversionJob job = seedJob("DONE", LocalDateTime.now());
        job.setOutputStorageKey(outputKey);
        job.setOutputFilename("report.xlsx");
        jobRepository.save(job);

        String html = mockMvc.perform(get("/app/projects/" + project.getId()))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertTrue(html.contains("AI conversions this month: 1 / 10"), "Quota line missing");
        assertTrue(html.contains("report.xlsx"), "Completed conversion badge missing");
        assertTrue(html.contains("/conversions/" + job.getId() + "/download"), "Download link missing");
    }

    @Test
    void v19MigrationCreatesFileConversionJobsTableOnH2() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS file_conversion_jobs");
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection,
                new ClassPathResource("db/migration/V19__add_file_conversion_jobs.sql"));
        }

        Integer tables = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'FILE_CONVERSION_JOBS'",
            Integer.class);
        assertEquals(1, tables);

        for (String column : new String[]{"PROJECT_ID", "UPLOADED_FILE_ID", "USER_ID", "TARGET_FORMAT",
                "STATUS", "ATTEMPTS", "MAX_ATTEMPTS", "NEXT_RUN_AT", "CUSTOM_INSTRUCTION",
                "HANDWRITING_HINT", "OUTPUT_FILENAME", "OUTPUT_STORAGE_KEY", "WARNINGS_JSON",
                "VERIFIED_CELL_COUNT", "ERROR_MESSAGE", "CREATED_AT", "UPDATED_AT", "COMPLETED_AT"}) {
            Integer found = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns WHERE table_name = 'FILE_CONVERSION_JOBS' "
                    + "AND column_name = ?", Integer.class, column);
            assertEquals(1, found, "Missing column " + column);
        }

        Integer indexes = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM information_schema.indexes WHERE index_name LIKE 'IDX_FILE_CONVERSION_JOBS%'",
            Integer.class);
        assertTrue(indexes != null && indexes >= 4, "Expected conversion job indexes, got " + indexes);

        // The recreated table is usable through the repository/entity mapping.
        UploadedFile file = saveUpload("report.pdf", "application/pdf", digitalPdf("Item 100"));
        FileConversionJob saved = seedJob("PENDING", LocalDateTime.now());
        assertNotNull(saved.getId());
        assertEquals(project.getId(), jdbcTemplate.queryForObject(
            "SELECT project_id FROM file_conversion_jobs WHERE id = ?", Long.class, saved.getId()));
        assertNotNull(file.getId());
        assertTrue(UUID.randomUUID().toString().length() > 0);
    }
}
