package com.example.briefdrop.service;

import com.example.briefdrop.entity.AgentJob;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.AgentJobRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Polls the agent jobs table and drives queued jobs through the matching agent.
 * Jobs are claimed on the scheduler thread and executed in parallel worker threads.
 */
@Service
public class AgentWorkerService {

    private static final Logger log = LoggerFactory.getLogger(AgentWorkerService.class);

    private static final String VERIFY_FAILED_FEEDBACK =
            "AI verification failed after multiple attempts. You can retry manually.";

    private final AgentJobRepository agentJobRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final AgentQueueService agentQueueService;
    private final VerifierAgent verifierAgent;
    private final ChaserAgent chaserAgent;
    private final BriefPackagerAgent briefPackagerAgent;
    private final NotificationService notificationService;

    private final ExecutorService executor = Executors.newFixedThreadPool(4);

    public AgentWorkerService(AgentJobRepository agentJobRepository,
                              UploadedFileRepository uploadedFileRepository,
                              AgentQueueService agentQueueService,
                              VerifierAgent verifierAgent,
                              ChaserAgent chaserAgent,
                              BriefPackagerAgent briefPackagerAgent,
                              NotificationService notificationService) {
        this.agentJobRepository = agentJobRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.agentQueueService = agentQueueService;
        this.verifierAgent = verifierAgent;
        this.chaserAgent = chaserAgent;
        this.briefPackagerAgent = briefPackagerAgent;
        this.notificationService = notificationService;
    }

    @Scheduled(fixedDelayString = "${briefdrop.agent.poll-ms:5000}")
    public void processPendingJobs() {
        List<AgentJob> jobs = agentJobRepository
                .findTop10ByStatusAndNextRunAtLessThanEqualOrderByNextRunAtAsc("PENDING", LocalDateTime.now());

        for (AgentJob job : jobs) {
            // Claim the job on the scheduler thread so the next poll does not pick it up again.
            job.setStatus("RUNNING");
            job.setAttempts(job.getAttempts() + 1);
            agentJobRepository.save(job);

            Long jobId = job.getId();
            executor.submit(() -> executeJob(jobId));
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
                job.setLastError("Bilinmeyen iş tipi: " + job.getJobType());
                agentJobRepository.save(job);
                return;
            }

            job.setStatus("DONE");
            job.setLastError(null);
            agentJobRepository.save(job);
        } catch (Exception e) {
            log.error("Agent job {} failed", job.getId(), e);
            job.setLastError(truncate(e.getMessage(), 1000));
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

    private void markVerificationError(AgentJob job) {
        UploadedFile file = job.getUploadedFile();
        if (file == null || file.getId() == null) {
            return;
        }

        UploadedFile fresh = uploadedFileRepository.findById(file.getId()).orElse(null);
        if (fresh == null) {
            return;
        }

        fresh.setAiStatus("ERROR");
        fresh.setAiFeedback(VERIFY_FAILED_FEEDBACK);
        uploadedFileRepository.save(fresh);

        Project project = fresh.getProject() != null ? fresh.getProject() : job.getProject();
        agentQueueService.log(project, fresh, "VERIFIER", "ERROR",
                "AI doğrulaması birden fazla denemede başarısız oldu. Manuel yeniden deneme gerekli.");

        if (project != null) {
            notificationService.notify(project.getUser(), project, "AI_ERROR", "AI verification failed",
                    "AI verification failed for \"" + project.getName()
                            + "\" after multiple attempts. You can retry manually.",
                    "/app/projects/" + project.getId());
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdown();
    }

    private String truncate(String message, int maxLength) {
        if (message == null) {
            return "Bilinmeyen hata";
        }
        return message.length() > maxLength ? message.substring(0, maxLength) : message;
    }
}
