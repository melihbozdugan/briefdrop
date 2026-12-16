package com.example.briefdrop.service;

import com.example.briefdrop.entity.FileConversionJob;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.FileConversionJobRepository;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.ReminderRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Deletes a project together with its dependent rows and stored files.
 *
 * <p>Only {@code agent_jobs}, {@code agent_logs} and {@code notifications} are
 * declared with {@code ON DELETE CASCADE}. {@code reminders} and
 * {@code uploaded_files} are enforced by plain foreign keys, so they are
 * removed explicitly before the project row itself.</p>
 */
@Service
public class ProjectDeletionService {

    private final ProjectRepository projectRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final ReminderRepository reminderRepository;
    private final FileConversionJobRepository fileConversionJobRepository;
    private final StorageService storageService;

    public ProjectDeletionService(ProjectRepository projectRepository,
                                  UploadedFileRepository uploadedFileRepository,
                                  ReminderRepository reminderRepository,
                                  FileConversionJobRepository fileConversionJobRepository,
                                  StorageService storageService) {
        this.projectRepository = projectRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.reminderRepository = reminderRepository;
        this.fileConversionJobRepository = fileConversionJobRepository;
        this.storageService = storageService;
    }

    /**
     * Deletes the project if it belongs to the given user.
     *
     * @return {@code true} if the project existed and was deleted, {@code false}
     *         when it is missing or owned by somebody else (nothing is touched).
     */
    @Transactional
    public boolean deleteOwnedProject(Long projectId, Long userId) {
        Project project = projectRepository.findByIdAndUserId(projectId, userId).orElse(null);
        if (project == null) {
            return false;
        }

        List<String> storageKeys = new ArrayList<>();
        uploadedFileRepository.findByProjectId(projectId).stream()
            .map(UploadedFile::getFilePath)
            .filter(key -> key != null && !key.isBlank())
            .forEach(storageKeys::add);

        List<FileConversionJob> conversionJobs = fileConversionJobRepository.findByProjectIdOrderByCreatedAtDesc(projectId);
        conversionJobs.stream()
            .map(FileConversionJob::getOutputStorageKey)
            .filter(key -> key != null && !key.isBlank())
            .forEach(storageKeys::add);

        // Foreign keys without ON DELETE CASCADE must be cleared first.
        reminderRepository.deleteByProjectId(projectId);
        reminderRepository.flush();

        // Remove conversion rows explicitly so this also works on schemas where
        // Hibernate created the FK without ON DELETE CASCADE.
        fileConversionJobRepository.deleteByProjectId(projectId);
        fileConversionJobRepository.flush();

        uploadedFileRepository.deleteByProjectId(projectId);
        uploadedFileRepository.flush();

        // agent_jobs, agent_logs and notifications are removed by DB cascade.
        projectRepository.delete(project);
        projectRepository.flush();

        // Physical files are removed only once the transaction has committed,
        // so a rollback never leaves the database pointing at deleted files.
        Runnable cleanup = () -> storageKeys.forEach(storageService::delete);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    cleanup.run();
                }
            });
        } else {
            cleanup.run();
        }

        return true;
    }
}
