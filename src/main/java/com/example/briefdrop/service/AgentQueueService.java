package com.example.briefdrop.service;

import com.example.briefdrop.entity.AgentJob;
import com.example.briefdrop.entity.AgentLog;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.AgentJobRepository;
import com.example.briefdrop.repository.AgentLogRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Persistence helpers for the AI agent engine: queueing jobs and writing activity logs.
 */
@Service
public class AgentQueueService {

    private final AgentJobRepository agentJobRepository;
    private final AgentLogRepository agentLogRepository;

    public AgentQueueService(AgentJobRepository agentJobRepository, AgentLogRepository agentLogRepository) {
        this.agentJobRepository = agentJobRepository;
        this.agentLogRepository = agentLogRepository;
    }

    public AgentJob enqueueVerifyFile(Project project, UploadedFile file, String language) {
        AgentJob job = new AgentJob();
        job.setProject(project);
        job.setUploadedFile(file);
        job.setJobType("VERIFY_FILE");
        job.setStatus("PENDING");
        job.setAttempts(0);
        job.setMaxAttempts(3);
        job.setNextRunAt(LocalDateTime.now());
        job.setLanguage(AiLanguage.normalize(language));
        return agentJobRepository.save(job);
    }

    public AgentJob enqueueChaseClient(Project project, String language) {
        return enqueueIfAbsent(project, "CHASE_CLIENT", language);
    }

    public AgentJob enqueuePackageBrief(Project project, String language) {
        return enqueueIfAbsent(project, "PACKAGE_BRIEF", language);
    }

    private AgentJob enqueueIfAbsent(Project project, String jobType, String language) {
        if (project == null || project.getId() == null) {
            return null;
        }

        boolean alreadyQueued = agentJobRepository.existsByProjectIdAndJobTypeAndStatusIn(
                project.getId(), jobType, List.of("PENDING", "RUNNING"));
        if (alreadyQueued) {
            return null;
        }

        AgentJob job = new AgentJob();
        job.setProject(project);
        job.setJobType(jobType);
        job.setStatus("PENDING");
        job.setAttempts(0);
        job.setMaxAttempts(3);
        job.setNextRunAt(LocalDateTime.now());
        job.setLanguage(AiLanguage.normalize(language));
        return agentJobRepository.save(job);
    }

    public AgentLog log(Project project, UploadedFile file, String agentName, String action, String summary) {
        AgentLog entry = new AgentLog();
        entry.setProject(project);
        entry.setUploadedFile(file);
        entry.setAgentName(agentName);
        entry.setAction(action);
        entry.setSummary(summary);
        return agentLogRepository.save(entry);
    }
}
