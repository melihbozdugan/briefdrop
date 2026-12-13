package com.example.briefdrop.service;

import com.example.briefdrop.dto.ProjectProgress;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.repository.FormFieldRepository;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the compact project rows used by the dashboard and the projects list.
 *
 * <p>Progress is resolved with three grouped queries (projects, field totals per
 * template, provisioned fields per project) instead of querying inside the view
 * loop, so the page cost stays constant as the list grows.</p>
 */
@Service
public class ProjectOverviewService {

    private final ProjectRepository projectRepository;
    private final FormFieldRepository formFieldRepository;
    private final UploadedFileRepository uploadedFileRepository;

    public ProjectOverviewService(ProjectRepository projectRepository,
                                  FormFieldRepository formFieldRepository,
                                  UploadedFileRepository uploadedFileRepository) {
        this.projectRepository = projectRepository;
        this.formFieldRepository = formFieldRepository;
        this.uploadedFileRepository = uploadedFileRepository;
    }

    @Transactional(readOnly = true)
    public List<ProjectProgress> buildRows(Long userId) {
        List<Project> projects = projectRepository.findByUserIdOrderByCreatedAtDesc(userId);
        if (projects.isEmpty()) {
            return List.of();
        }

        List<Long> projectIds = new ArrayList<>(projects.size());
        Set<Long> templateIds = new HashSet<>();
        for (Project project : projects) {
            projectIds.add(project.getId());
            if (project.getTemplate() != null) {
                templateIds.add(project.getTemplate().getId());
            }
        }

        Map<Long, Long> totalsByTemplate = new HashMap<>();
        if (!templateIds.isEmpty()) {
            for (Object[] row : formFieldRepository.countByTemplateIds(templateIds)) {
                totalsByTemplate.put((Long) row[0], ((Number) row[1]).longValue());
            }
        }

        Map<Long, Long> completedByProject = new HashMap<>();
        for (Object[] row : uploadedFileRepository.countProvisionedFieldsByProjectIds(projectIds)) {
            completedByProject.put((Long) row[0], ((Number) row[1]).longValue());
        }

        Set<Long> needsFixProjects = new HashSet<>(
            uploadedFileRepository.findProjectIdsWithNeedsFix(projectIds));

        List<ProjectProgress> rows = new ArrayList<>(projects.size());
        for (Project project : projects) {
            long total = project.getTemplate() == null
                ? 0
                : totalsByTemplate.getOrDefault(project.getTemplate().getId(), 0L);
            long completed = Math.min(completedByProject.getOrDefault(project.getId(), 0L), total);
            int percent = total == 0 ? 0 : (int) Math.round((completed * 100.0) / total);

            rows.add(new ProjectProgress(
                project.getId(),
                project.getName(),
                project.getClientName(),
                project.getClientEmail(),
                project.getDueDate(),
                statusKey(project, completed, needsFixProjects.contains(project.getId())),
                completed,
                total,
                percent));
        }
        return rows;
    }

    private String statusKey(Project project, long completedItems, boolean needsFix) {
        if ("COMPLETED".equals(project.getStatus())) {
            return ProjectProgress.STATUS_COMPLETED;
        }
        if (needsFix) {
            return ProjectProgress.STATUS_NEEDS_REVISION;
        }
        if (completedItems == 0) {
            return ProjectProgress.STATUS_DRAFT;
        }
        return ProjectProgress.STATUS_AWAITING_CLIENT;
    }
}
