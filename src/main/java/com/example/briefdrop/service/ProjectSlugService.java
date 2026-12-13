package com.example.briefdrop.service;

import com.example.briefdrop.entity.Project;
import com.example.briefdrop.repository.ProjectRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Assigns short, URL-safe slugs to projects and keeps them unique.
 *
 * <p>Slugs follow the {@link SlugGenerator} format (readable prefix plus a
 * four-character suffix) and are regenerated when a collision is detected in
 * the database. A startup backfill covers any project that still has no slug,
 * for example when a row was inserted outside the normal controller path.</p>
 */
@Service
public class ProjectSlugService {

    private static final Logger log = LoggerFactory.getLogger(ProjectSlugService.class);
    private static final int MAX_GENERATE_ATTEMPTS = 30;

    private final ProjectRepository projectRepository;

    public ProjectSlugService(ProjectRepository projectRepository) {
        this.projectRepository = projectRepository;
    }

    /** Generates a slug that is not already used by any project. */
    public String generateUniqueSlug(String projectName) {
        for (int attempt = 0; attempt < MAX_GENERATE_ATTEMPTS; attempt++) {
            String candidate = SlugGenerator.generate(projectName);
            if (!projectRepository.existsBySlug(candidate)) {
                return candidate;
            }
        }
        // Extremely unlikely fallback: widen the suffix until the slug is free.
        String prefix = SlugGenerator.prefix(projectName);
        String fallback;
        do {
            fallback = prefix + "-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        } while (projectRepository.existsBySlug(fallback));
        return fallback;
    }

    /** Ensures the given (possibly unsaved) project has a unique slug. */
    public void assignSlugIfMissing(Project project) {
        if (project.getSlug() == null || project.getSlug().isBlank()) {
            project.setSlug(generateUniqueSlug(project.getName()));
        }
    }

    /**
     * Idempotently fills in a slug for every project that does not have one.
     * Runs once the application is ready; existing slugs are never changed.
     */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void backfillMissingSlugs() {
        List<Project> missing = projectRepository.findWithoutSlug();
        if (missing.isEmpty()) {
            return;
        }
        for (Project project : missing) {
            assignSlugIfMissing(project);
        }
        projectRepository.saveAll(missing);
        log.info("Assigned short-link slugs to {} project(s)", missing.size());
    }
}
