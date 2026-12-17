package com.example.briefdrop.controller;

import com.example.briefdrop.conversion.ConversionQuotaService;
import com.example.briefdrop.conversion.ConversionWarning;
import com.example.briefdrop.entity.FileConversionJob;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.FileConversionJobRepository;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UserRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Project-level view of AI file conversion jobs, used by the background
 * conversion panel. Owner-only: another user's project is reported as 404.
 */
@RestController
public class ProjectConversionController {

    private static final int MAX_JOBS = 20;

    private final ProjectRepository projectRepository;
    private final UserRepository userRepository;
    private final FileConversionJobRepository jobRepository;
    private final ConversionQuotaService quotaService;
    private final ObjectMapper objectMapper;

    public ProjectConversionController(ProjectRepository projectRepository,
                                       UserRepository userRepository,
                                       FileConversionJobRepository jobRepository,
                                       ConversionQuotaService quotaService,
                                       ObjectMapper objectMapper) {
        this.projectRepository = projectRepository;
        this.userRepository = userRepository;
        this.jobRepository = jobRepository;
        this.quotaService = quotaService;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/app/projects/{projectId}/conversions")
    public ResponseEntity<?> list(@PathVariable Long projectId,
                                  @AuthenticationPrincipal UserDetails principal) {
        if (principal == null) {
            return error(HttpStatus.UNAUTHORIZED, "Authentication is required.");
        }
        User user = userRepository.findByEmail(principal.getUsername()).orElse(null);
        if (user == null) {
            return error(HttpStatus.UNAUTHORIZED, "Authentication is required.");
        }
        Project project = projectRepository.findByIdAndUserId(projectId, user.getId()).orElse(null);
        if (project == null) {
            return error(HttpStatus.NOT_FOUND, "Project not found.");
        }

        List<FileConversionJob> all = jobRepository.findByProjectIdOrderByCreatedAtDesc(projectId);
        List<Map<String, Object>> jobs = new ArrayList<>();
        for (FileConversionJob job : all) {
            if (jobs.size() >= MAX_JOBS) {
                break;
            }
            jobs.add(toJson(job, projectId));
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobs", jobs);
        body.put("conversions", jobs);
        body.put("quotaUsed", quotaService.getUsedThisMonth(user.getId()));
        body.put("quotaLimit", quotaService.getMonthlyLimit(user));
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_JSON)
            .body(body);
    }

    private Map<String, Object> toJson(FileConversionJob job, Long projectId) {
        List<ConversionWarning> warnings = parseWarnings(job.getWarningsJson());
        Long uploadedFileId = job.getUploadedFile() != null ? job.getUploadedFile().getId() : null;
        boolean done = "DONE".equals(job.getStatus());
        String downloadUrl = null;
        if (done && uploadedFileId != null) {
            downloadUrl = "/app/projects/" + projectId + "/files/" + uploadedFileId
                + "/conversions/" + job.getId() + "/download";
        }
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("jobId", job.getId());
        item.put("id", job.getId());
        item.put("uploadedFileId", uploadedFileId);
        item.put("fileId", uploadedFileId);
        item.put("sourceFilename", job.getSourceFilename());
        item.put("sourceFormat", extensionOf(job.getSourceFilename()));
        item.put("targetFormat", job.getTargetFormat());
        item.put("status", job.getStatus());
        item.put("outputFilename", job.getOutputFilename());
        item.put("warningCount", warnings.size());
        item.put("verifiedCellCount", job.getVerifiedCellCount());
        item.put("warnings", warnings);
        item.put("errorMessage", job.getErrorMessage());
        item.put("error", job.getErrorMessage());
        item.put("downloadUrl", downloadUrl);
        item.put("createdAt", job.getCreatedAt() == null ? null : job.getCreatedAt().toString());
        item.put("completedAt", job.getCompletedAt() == null ? null : job.getCompletedAt().toString());
        return item;
    }

    private List<ConversionWarning> parseWarnings(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<ConversionWarning> warnings = objectMapper.readValue(
                json, new TypeReference<List<ConversionWarning>>() { });
            return warnings == null ? List.of() : warnings;
        } catch (IOException e) {
            return List.of();
        }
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

    private ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status)
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("error", message));
    }
}
