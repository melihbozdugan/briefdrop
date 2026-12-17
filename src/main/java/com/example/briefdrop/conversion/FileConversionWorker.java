package com.example.briefdrop.conversion;

import com.example.briefdrop.entity.FileConversionJob;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.FileConversionJobRepository;
import com.example.briefdrop.service.NotificationService;
import com.example.briefdrop.service.StorageService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.MessageSource;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Polls pending AI file conversion jobs and executes them on a bounded pool.
 *
 * <p>409/429 rate limits are retried after 20 seconds up to 5 attempts; other
 * failures back off by {@code 30s * attempts} up to {@code maxAttempts} (3).
 * Interrupted RUNNING jobs are recovered on application startup.</p>
 */
@Service
public class FileConversionWorker {

    private static final Logger log = LoggerFactory.getLogger(FileConversionWorker.class);

    private final FileConversionJobRepository jobRepository;
    private final StorageService storageService;
    private final AiConversionClient aiConversionClient;
    private final AiOutputBuilder outputBuilder;
    private final ObjectMapper objectMapper;
    private final NotificationService notificationService;
    private final MessageSource messageSource;
    private final int maxPdfPages;
    private final int minPdfTextLength;
    private final ExecutorService executor;

    public FileConversionWorker(FileConversionJobRepository jobRepository,
                                StorageService storageService,
                                AiConversionClient aiConversionClient,
                                AiOutputBuilder outputBuilder,
                                ObjectMapper objectMapper,
                                NotificationService notificationService,
                                MessageSource messageSource,
                                @Value("${briefdrop.ai.conversion.max-pdf-pages:5}") int maxPdfPages,
                                @Value("${briefdrop.ai.conversion.min-pdf-text-length:50}") int minPdfTextLength,
                                @Value("${briefdrop.ai.concurrency:2}") int aiConcurrency) {
        this.jobRepository = jobRepository;
        this.storageService = storageService;
        this.aiConversionClient = aiConversionClient;
        this.outputBuilder = outputBuilder;
        this.objectMapper = objectMapper;
        this.notificationService = notificationService;
        this.messageSource = messageSource;
        this.maxPdfPages = Math.max(1, maxPdfPages);
        this.minPdfTextLength = Math.max(0, minPdfTextLength);
        this.executor = Executors.newFixedThreadPool(Math.max(1, aiConcurrency));
    }

    @Scheduled(fixedDelayString = "${briefdrop.ai.conversion.poll-ms:3000}")
    public void processPendingJobs() {
        recoverStaleRunningJobs();
        List<FileConversionJob> jobs = jobRepository
            .findTop10ByStatusAndNextRunAtLessThanEqualOrderByNextRunAtAsc("PENDING", LocalDateTime.now());

        for (FileConversionJob job : jobs) {
            int claimed = jobRepository.claimPendingJob(job.getId(), LocalDateTime.now());
            if (claimed == 1) {
                Long jobId = job.getId();
                executor.submit(() -> executeJob(jobId));
            }
        }
    }

    /**
     * Called after a conversion request commits so the new job starts
     * immediately instead of waiting for the next scheduled poll.
     */
    public void triggerNow() {
        processPendingJobs();
    }

    /**
     * A RUNNING job whose row has not changed for four minutes is treated as
     * orphaned (crash, deploy or a hung upstream request) and re-queued while
     * retries remain, otherwise marked FAILED so quota/UI never stick forever.
     */
    private void recoverStaleRunningJobs() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(4);
        List<FileConversionJob> stale = jobRepository.findByStatusAndUpdatedAtBefore("RUNNING", cutoff);
        if (stale.isEmpty()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        for (FileConversionJob job : stale) {
            boolean failed = false;
            if (job.getAttempts() < job.getMaxAttempts()) {
                job.setStatus("PENDING");
                job.setNextRunAt(now);
            } else {
                job.setStatus("FAILED");
                job.setCompletedAt(now);
                if (job.getErrorMessage() == null || job.getErrorMessage().isBlank()) {
                    job.setErrorMessage("The conversion timed out before it could finish.");
                }
                failed = true;
            }
            jobRepository.save(job);
            if (failed) {
                notifyTerminal(job);
            }
        }
        log.warn("Recovered {} stale RUNNING file conversion job(s)", stale.size());
    }

    /**
     * Puts jobs left RUNNING by a crash/redeploy back into PENDING while
     * retries remain, or fails them once attempts are exhausted.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void recoverInterruptedJobs() {
        List<FileConversionJob> running = jobRepository.findByStatus("RUNNING");
        LocalDateTime now = LocalDateTime.now();
        for (FileConversionJob job : running) {
            if (job.getAttempts() < job.getMaxAttempts()) {
                job.setStatus("PENDING");
                job.setNextRunAt(now);
            } else {
                job.setStatus("FAILED");
                if (job.getErrorMessage() == null || job.getErrorMessage().isBlank()) {
                    job.setErrorMessage("The conversion job was interrupted while the application restarted.");
                }
            }
            jobRepository.save(job);
        }
        if (!running.isEmpty()) {
            log.info("Recovered {} interrupted file conversion job(s) after startup", running.size());
        }
    }

    void executeJob(Long jobId) {
        FileConversionJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }

        try {
            UploadedFile file = job.getUploadedFile();
            if (file == null || file.getFilePath() == null || file.getFilePath().isBlank()) {
                failJob(job, "The source file is missing.");
                return;
            }
            byte[] inputBytes = storageService.loadBytes(file.getFilePath());
            String sourceFilename = (job.getSourceFilename() != null && !job.getSourceFilename().isBlank())
                ? job.getSourceFilename()
                : (file.getOriginalFilename() != null ? file.getOriginalFilename() : file.getFilePath());
            String targetFormat = job.getTargetFormat() == null
                ? "" : job.getTargetFormat().trim().toLowerCase(Locale.ROOT);

            boolean isPdf = "pdf".equals(extensionOf(sourceFilename));
            String sourceText = "";
            boolean digitalPdf = false;
            if (isPdf) {
                try {
                    int pageCount = PdfSupport.pageCount(inputBytes);
                    if (pageCount > maxPdfPages) {
                        failJob(job, "The PDF has " + pageCount + " pages; the limit is " + maxPdfPages + " pages.");
                        return;
                    }
                    String extracted = PdfSupport.extractText(inputBytes);
                    if (extracted != null && extracted.trim().length() >= minPdfTextLength) {
                        sourceText = extracted;
                        digitalPdf = true;
                    }
                } catch (IOException e) {
                    failJob(job, "The PDF file could not be read.");
                    return;
                }
            }

            AiConversionRequest request = new AiConversionRequest(
                sourceFilename,
                targetFormat,
                inputBytes,
                sourceText,
                digitalPdf,
                job.getCustomInstruction(),
                job.isHandwritingHint());

            AiConversionResponse response = aiConversionClient.convert(request);
            BuiltConversion built = outputBuilder.build(
                sourceFilename,
                targetFormat,
                response.content(),
                sourceText,
                digitalPdf,
                response.warnings(),
                response.verifiedCellCount());

            String storageKey = storageService.storeBytes(built.bytes(), built.outputFilename());

            job.setOutputFilename(built.outputFilename());
            job.setOutputStorageKey(storageKey);
            job.setOutputContentType(built.contentType());
            job.setOutputSize((long) built.bytes().length);
            job.setWarningsJson(writeWarnings(built.warnings()));
            job.setVerifiedCellCount(built.verifiedCellCount());
            job.setStatus("DONE");
            job.setErrorMessage(null);
            job.setCompletedAt(LocalDateTime.now());
            if (saveIfPresent(job)) {
                notifyTerminal(job);
            }
        } catch (Exception e) {
            log.error("File conversion job {} failed", job.getId(), e);
            if (!jobRepository.existsById(job.getId())) {
                return;
            }
            String message = truncate(e.getMessage(), 1000);
            job.setErrorMessage(message);

            if (isRateLimitError(e) && job.getAttempts() < 5) {
                job.setStatus("PENDING");
                job.setNextRunAt(LocalDateTime.now().plusSeconds(20));
                jobRepository.save(job);
                return;
            }
            if (job.getAttempts() < job.getMaxAttempts()) {
                job.setStatus("PENDING");
                job.setNextRunAt(LocalDateTime.now().plusSeconds(30L * job.getAttempts()));
                jobRepository.save(job);
            } else {
                job.setStatus("FAILED");
                job.setCompletedAt(LocalDateTime.now());
                jobRepository.save(job);
                notifyTerminal(job);
            }
        }
    }

    private void failJob(FileConversionJob job, String message) {
        job.setStatus("FAILED");
        job.setErrorMessage(message);
        job.setCompletedAt(LocalDateTime.now());
        if (saveIfPresent(job)) {
            notifyTerminal(job);
        }
    }

    private boolean saveIfPresent(FileConversionJob job) {
        if (job.getId() != null && jobRepository.existsById(job.getId())) {
            jobRepository.save(job);
            return true;
        }
        return false;
    }

    private void notifyTerminal(FileConversionJob job) {
        if (job == null || job.getUser() == null) {
            return;
        }
        boolean done = "DONE".equals(job.getStatus());
        String target = job.getTargetFormat() == null || job.getTargetFormat().isBlank()
            ? "" : job.getTargetFormat().trim().toUpperCase(Locale.ROOT);
        Long projectId = job.getProject() != null ? job.getProject().getId() : null;
        String link = projectId != null ? "/app/projects/" + projectId + "#conversions" : "/app/projects";
        Locale locale = notificationLocale(job);
        String source = (job.getSourceFilename() == null || job.getSourceFilename().isBlank())
            ? messageSource.getMessage("notification.conversion.sourceFallback", null, "Your file", locale)
            : job.getSourceFilename();
        try {
            if (done) {
                String title = messageSource.getMessage(
                    "notification.conversionDone.title", null, "File conversion ready", locale);
                String message = messageSource.getMessage(
                    "notification.conversionDone.message", new Object[]{source, target},
                    source + " was converted to " + target + " and is ready to download.", locale);
                notificationService.notify(
                    job.getUser(), job.getProject(), "CONVERSION_DONE", title, message, link);
            } else {
                String reason = job.getErrorMessage() == null || job.getErrorMessage().isBlank()
                    ? null : truncate(job.getErrorMessage(), 240);
                String title = messageSource.getMessage(
                    "notification.conversionFailed.title", null, "File conversion failed", locale);
                String message = reason == null
                    ? messageSource.getMessage("notification.conversionFailed.message",
                        new Object[]{source, target},
                        source + " could not be converted to " + target + ".", locale)
                    : messageSource.getMessage("notification.conversionFailed.withReason",
                        new Object[]{source, target, reason},
                        source + " could not be converted to " + target + ". " + reason, locale);
                notificationService.notify(
                    job.getUser(), job.getProject(), "CONVERSION_FAILED", title, message, link);
            }
        } catch (RuntimeException e) {
            log.warn("Could not create conversion notification for job {}: {}",
                job.getId(), e.getClass().getSimpleName());
        }
    }

    private Locale notificationLocale(FileConversionJob job) {
        String preferred = job.getUser() != null ? job.getUser().getPreferredLanguage() : null;
        if ("tr".equalsIgnoreCase(preferred)) {
            return Locale.forLanguageTag("tr");
        }
        return Locale.ENGLISH;
    }

    private String writeWarnings(List<ConversionWarning> warnings) {
        try {
            return objectMapper.writeValueAsString(warnings == null ? List.of() : warnings);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private boolean isRateLimitError(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof HttpClientErrorException.TooManyRequests
                    || current instanceof HttpClientErrorException.Conflict) {
                return true;
            }
            String message = current.getMessage();
            if (message != null) {
                String normalized = message.toLowerCase(Locale.ROOT);
                if (normalized.contains("429")
                        || normalized.contains("409")
                        || normalized.contains("fair_share_limit_exceeded")
                        || normalized.contains("too many requests")) {
                    return true;
                }
            }
            Throwable cause = current.getCause();
            current = (cause == current) ? null : cause;
        }
        return false;
    }

    private String truncate(String message, int maxLength) {
        if (message == null || message.isBlank()) {
            return "Conversion failed.";
        }
        return message.length() > maxLength ? message.substring(0, maxLength) : message;
    }

    private String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        String name = filename.trim();
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return "";
        }
        return name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
    }
}
