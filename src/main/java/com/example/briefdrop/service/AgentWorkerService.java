package com.example.briefdrop.service;

import com.example.briefdrop.entity.AgentJob;
import com.example.briefdrop.repository.AgentJobRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Polls the agent jobs table and drives queued jobs through the matching agent.
 */
@Service
public class AgentWorkerService {

    private static final Logger log = LoggerFactory.getLogger(AgentWorkerService.class);

    private final AgentJobRepository agentJobRepository;
    private final VerifierAgent verifierAgent;
    private final ChaserAgent chaserAgent;
    private final BriefPackagerAgent briefPackagerAgent;

    public AgentWorkerService(AgentJobRepository agentJobRepository,
                              VerifierAgent verifierAgent,
                              ChaserAgent chaserAgent,
                              BriefPackagerAgent briefPackagerAgent) {
        this.agentJobRepository = agentJobRepository;
        this.verifierAgent = verifierAgent;
        this.chaserAgent = chaserAgent;
        this.briefPackagerAgent = briefPackagerAgent;
    }

    @Scheduled(fixedDelayString = "${briefdrop.agent.poll-ms:5000}")
    public void processPendingJobs() {
        List<AgentJob> jobs = agentJobRepository
                .findTop10ByStatusAndNextRunAtLessThanEqualOrderByNextRunAtAsc("PENDING", LocalDateTime.now());

        for (AgentJob job : jobs) {
            process(job);
        }
    }

    private void process(AgentJob job) {
        job.setStatus("RUNNING");
        job.setAttempts(job.getAttempts() + 1);
        agentJobRepository.save(job);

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
            } else {
                job.setStatus("FAILED");
            }
            agentJobRepository.save(job);
        }
    }

    private String truncate(String message, int maxLength) {
        if (message == null) {
            return "Bilinmeyen hata";
        }
        return message.length() > maxLength ? message.substring(0, maxLength) : message;
    }
}
