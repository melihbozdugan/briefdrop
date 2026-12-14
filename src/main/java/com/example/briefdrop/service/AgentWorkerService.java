package com.example.briefdrop.service;

import com.example.briefdrop.entity.AgentJob;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.AgentJobRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Polls the agent jobs table and drives queued jobs through the matching agent.
 * Jobs are claimed on the scheduler thread and executed in parallel worker threads.
 */
@Service
public class AgentWorkerService {

    private static final Logger log = LoggerFactory.getLogger(AgentWorkerService.class);

    private final AgentJobRepository agentJobRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final AgentQueueService agentQueueService;
    private final VerifierAgent verifierAgent;
    private final ChaserAgent chaserAgent;
    private final BriefPackagerAgent briefPackagerAgent;
    private final NotificationService notificationService;

    private final ExecutorService executor;

    public AgentWorkerService(AgentJobRepository agentJobRepository,
                              UploadedFileRepository uploadedFileRepository,
                              AgentQueueService agentQueueService,
                              VerifierAgent verifierAgent,
                              ChaserAgent chaserAgent,
                              BriefPackagerAgent briefPackagerAgent,
                              NotificationService notificationService,
                              @Value("${briefdrop.ai.concurrency:2}") int aiConcurrency) {
        this.agentJobRepository = agentJobRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.agentQueueService = agentQueueService;
        this.verifierAgent = verifierAgent;
        this.chaserAgent = chaserAgent;
        this.briefPackagerAgent = briefPackagerAgent;
        this.notificationService = notificationService;
        // Keep the pool aligned with EVREN's 2 concurrent request limit by default.
        this.executor = Executors.newFixedThreadPool(Math.max(1, aiConcurrency));
    }

    @Scheduled(fixedDelayString = "${briefdrop.agent.poll-ms:5000}")
    public void processPendingJobs() {
        List<AgentJob> jobs = agentJobRepository
                .findTop10ByStatusAndNextRunAtLessThanEqualOrderByNextRunAtAsc("PENDING", LocalDateTime.now());

        for (AgentJob job : jobs) {
            // Atomic conditional update: only the winner of the race owns the job.
            int claimed = agentJobRepository.claimPendingJob(job.getId(), LocalDateTime.now());
            if (claimed == 1) {
                Long jobId = job.getId();
                executor.submit(() -> executeJob(jobId));
            }
        }
    }

    /**
     * A crash or redeploy can leave jobs stuck in RUNNING. On startup put them
     * back into PENDING while retries remain; exhausted jobs are failed so they
     * no longer block the queue.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void recoverInterruptedJobs() {
        List<AgentJob> running = agentJobRepository.findByStatus("RUNNING");
        LocalDateTime now = LocalDateTime.now();
        for (AgentJob job : running) {
            if (job.getAttempts() < job.getMaxAttempts()) {
                job.setStatus("PENDING");
                job.setNextRunAt(now);
            } else {
                job.setStatus("FAILED");
                if (job.getLastError() == null || job.getLastError().isBlank()) {
                    job.setLastError(AiLanguage.pick(AiLanguage.normalize(job.getLanguage()),
                        "Uygulama yeniden başlarken iş yarıda kaldı.",
                        "The job was interrupted while the application restarted."));
                }
            }
            agentJobRepository.save(job);
        }
        if (!running.isEmpty()) {
            log.info("Recovered {} interrupted agent job(s) after startup", running.size());
        }
    }

    void executeJob(Long jobId) {
        AgentJob job = agentJobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }

        try {
            if ("VERIFY_FILE".equals(job.getJobType())) {
                verifierAgent.verify(job);
            } else if ("CHASE_CLIENT".equals(job.getJobType())) {
                chaserAgent.chase(job);
            } else if ("PACKAGE_BRIEF".equals(job.getJobType())) {
                briefPackagerAgent.packageBrief(job);
            } else {
                job.setStatus("FAILED");
                String language = AiLanguage.normalize(job.getLanguage());
                job.setLastError(AiLanguage.pick(language,
                        "Bilinmeyen iş tipi: ", "Unknown job type: ") + job.getJobType());
                agentJobRepository.save(job);
                return;
            }

            job.setStatus("DONE");
            job.setLastError(null);
            agentJobRepository.save(job);
        } catch (Exception e) {
            log.error("Agent job {} failed", job.getId(), e);
            job.setLastError(truncate(e.getMessage(), 1000, job.getLanguage()));

            // EVREN rate limits (HTTP 429 / fair_share_limit_exceeded) are transient.
            // Back off briefly instead of failing the job immediately.
            if (isRateLimitError(e) && job.getAttempts() < 5) {
                job.setStatus("PENDING");
                job.setNextRunAt(LocalDateTime.now().plusSeconds(20));
                agentJobRepository.save(job);
                return;
            }

            if (job.getAttempts() < job.getMaxAttempts()) {
                job.setStatus("PENDING");
                job.setNextRunAt(LocalDateTime.now().plusSeconds(30L * job.getAttempts()));
                agentJobRepository.save(job);
            } else {
                job.setStatus("FAILED");
                agentJobRepository.save(job);
                if ("VERIFY_FILE".equals(job.getJobType())) {
                    markVerificationError(job);
                }
            }
        }
    }

    private boolean isRateLimitError(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof HttpClientErrorException.TooManyRequests) {
                return true;
            }
            String message = current.getMessage();
            if (message != null) {
                String normalized = message.toLowerCase(Locale.ROOT);
                if (normalized.contains("429")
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

    private void markVerificationError(AgentJob job) {
        String language = AiLanguage.normalize(job.getLanguage());
        UploadedFile file = job.getUploadedFile();
        if (file == null || file.getId() == null) {
            return;
        }

        UploadedFile fresh = uploadedFileRepository.findById(file.getId()).orElse(null);
        if (fresh == null) {
            return;
        }

        String failureFeedback = AiLanguage.pick(language,
                "AI doğrulaması birden fazla denemede başarısız oldu. Manuel olarak yeniden deneyebilirsiniz.",
                "AI verification failed after multiple attempts. You can retry manually.");

        fresh.setAiStatus("ERROR");
        fresh.setAiFeedback(failureFeedback);
        uploadedFileRepository.save(fresh);

        Project project = fresh.getProject() != null ? fresh.getProject() : job.getProject();
        agentQueueService.log(project, fresh, "VERIFIER", "ERROR",
                AiLanguage.pick(language,
                        "AI doğrulaması birden fazla denemede başarısız oldu. Manuel yeniden deneme gerekli.",
                        "AI verification failed after multiple attempts. A manual retry is required."));

        if (project != null) {
            String title = AiLanguage.pick(language,
                    "AI doğrulaması başarısız", "AI verification failed");
            String message = AiLanguage.pick(language,
                    "\"" + project.getName() + "\" için AI doğrulaması birden fazla denemede başarısız oldu. "
                            + "Manuel olarak yeniden deneyebilirsiniz.",
                    "AI verification failed for \"" + project.getName()
                            + "\" after multiple attempts. You can retry manually.");
            notificationService.notify(project.getUser(), project, "AI_ERROR", title, message,
                    "/app/projects/" + project.getId());
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
    }

    private String truncate(String message, int maxLength) {
        return truncate(message, maxLength, AiLanguage.SCHEDULED_DEFAULT);
    }

    private String truncate(String message, int maxLength, String language) {
        if (message == null) {
            return AiLanguage.pick(language, "Bilinmeyen hata", "Unknown error");
        }
        return message.length() > maxLength ? message.substring(0, maxLength) : message;
    }
}
