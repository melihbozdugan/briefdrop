package com.example.briefdrop;

import com.example.briefdrop.conversion.AiConversionClient;
import com.example.briefdrop.conversion.AiConversionRequest;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.HttpClientErrorException;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class FileConversionFailureLocalizationTest {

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

    @MockitoBean
    private AiConversionClient aiConversionClient;

    @BeforeEach
    void clean() {
        notificationRepository.deleteAll();
        jobRepository.deleteAll();
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();
    }

    @AfterEach
    void cleanUp() {
        clean();
    }

    private FileConversionJob seedJob(User owner, String language, String filename, int maxAttempts, int attempts)
            throws Exception {
        User user = new User("conv-" + language + "-" + System.nanoTime() + "@briefdrop.test",
            "{noop}secret", "Conversion Owner");
        user.setPreferredLanguage(language);
        user = userRepository.save(user);
        if (owner != null) {
            user = owner;
        }

        Template template = new Template();
        template.setUser(user);
        template.setName("Conversion Failure Template");
        template.setAdhoc(true);

        FormField field = new FormField();
        field.setTemplate(template);
        field.setLabel("Source file");
        field.setFieldType("FILE");
        field.setRequired(true);
        field.setSortOrder(0);
        template.getFields().add(field);
        templateRepository.save(template);

        Project project = new Project();
        project.setUser(user);
        project.setTemplate(template);
        project.setName("Conversion Failure Project");
        project.setStatus("IN_PROGRESS");
        project.setSlug("conv-failure-" + System.nanoTime());
        project = projectRepository.save(project);

        String key = storageService.storeBytes("plain text source".getBytes(StandardCharsets.UTF_8), filename);
        UploadedFile file = new UploadedFile();
        file.setProject(project);
        file.setFormField(field);
        file.setFilePath(key);
        file.setOriginalFilename(filename);
        file.setFileSize(19L);
        file.setAiStatus("APPROVED");
        file = uploadedFileRepository.save(file);

        FileConversionJob job = new FileConversionJob();
        job.setProject(project);
        job.setUser(user);
        job.setUploadedFile(file);
        job.setSourceFilename(filename);
        job.setTargetFormat("xlsx");
        job.setStatus("PENDING");
        job.setMaxAttempts(maxAttempts);
        job.setAttempts(attempts);
        return jobRepository.save(job);
    }

    private FileConversionJob awaitFinished(Long jobId) throws Exception {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            FileConversionJob job = jobRepository.findById(jobId).orElse(null);
            if (job != null && ("DONE".equals(job.getStatus()) || "FAILED".equals(job.getStatus()))) {
                return job;
            }
            Thread.sleep(50);
        }
        return jobRepository.findById(jobId).orElse(null);
    }

    private void runWorkerAndAwait(FileConversionJob job) throws Exception {
        worker.processPendingJobs();
        FileConversionJob finished = awaitFinished(job.getId());
        assertNotNull(finished);
        assertEquals("FAILED", finished.getStatus());
    }

    private List<Notification> notificationsFor(FileConversionJob job) {
        return notificationRepository.findByUserIdAndReadFalse(job.getUser().getId());
    }

    @Test
    void genericAiFailureStoresCleanLocalizedEnglishMessageAndNoRawExceptionText() throws Exception {
        when(aiConversionClient.convert(any(AiConversionRequest.class)))
            .thenThrow(new RuntimeException(
                "Error while extracting response for type [java.lang.String] and content type [application/octet-stream]; Exception"));

        FileConversionJob job = seedJob(null, "en", "source.txt", 1, 0);
        runWorkerAndAwait(job);

        FileConversionJob finished = jobRepository.findById(job.getId()).orElseThrow();
        String expected = "A temporary service error occurred during conversion. Your quota was not charged; please try again.";
        assertEquals(expected, finished.getErrorMessage());
        assertFalse(finished.getErrorMessage().contains("Error while extracting"));
        assertFalse(finished.getErrorMessage().contains("Exception"));

        List<Notification> notifications = notificationsFor(job);
        Notification failed = notifications.stream()
            .filter(n -> "CONVERSION_FAILED".equals(n.getType()))
            .findFirst().orElseThrow();
        assertTrue(failed.getMessage().contains(expected));
        assertFalse(failed.getMessage().contains("Error while extracting"));
        assertFalse(failed.getMessage().contains("Exception"));
    }

    @Test
    void genericAiFailureStoresCleanLocalizedTurkishMessageAndNotification() throws Exception {
        when(aiConversionClient.convert(any(AiConversionRequest.class)))
            .thenThrow(new RuntimeException("Error while extracting response; Exception in thread"));

        FileConversionJob job = seedJob(null, "tr", "source.txt", 1, 0);
        runWorkerAndAwait(job);

        FileConversionJob finished = jobRepository.findById(job.getId()).orElseThrow();
        String expected = "Dönüşüm sırasında geçici bir servis hatası oluştu. Kotanızdan düşülmedi; tekrar deneyebilirsiniz.";
        assertEquals(expected, finished.getErrorMessage());
        assertFalse(finished.getErrorMessage().contains("Exception"));

        Notification failed = notificationsFor(job).stream()
            .filter(n -> "CONVERSION_FAILED".equals(n.getType()))
            .findFirst().orElseThrow();
        assertTrue(failed.getMessage().contains(expected));
        assertFalse(failed.getMessage().contains("Error while extracting"));
    }

    @Test
    void rateLimitFailureUsesCleanLocalizedMessageAfterRetriesExhausted() throws Exception {
        when(aiConversionClient.convert(any(AiConversionRequest.class)))
            .thenThrow(HttpClientErrorException.create(HttpStatusCode.valueOf(429), "Too Many Requests",
                new HttpHeaders(), new byte[0], StandardCharsets.UTF_8));

        FileConversionJob job = seedJob(null, "en", "source.txt", 5, 5);
        runWorkerAndAwait(job);

        FileConversionJob finished = jobRepository.findById(job.getId()).orElseThrow();
        assertEquals("The AI service is currently busy. Please try again in a few minutes.",
            finished.getErrorMessage());
        assertFalse(finished.getErrorMessage().contains("Exception"));
        assertTrue(notificationsFor(job).stream().anyMatch(n -> "CONVERSION_FAILED".equals(n.getType())
            && n.getMessage().contains("The AI service is currently busy")));
    }

    @Test
    void timeoutFailureUsesCleanLocalizedMessage() throws Exception {
        when(aiConversionClient.convert(any(AiConversionRequest.class)))
            .thenThrow(new RuntimeException("Request timed out while waiting for AI response"));

        FileConversionJob job = seedJob(null, "tr", "source.txt", 1, 0);
        runWorkerAndAwait(job);

        FileConversionJob finished = jobRepository.findById(job.getId()).orElseThrow();
        assertEquals("Dönüşüm zaman aşımına uğradı. Daha küçük bir dosya ile tekrar deneyin.",
            finished.getErrorMessage());
    }
}
