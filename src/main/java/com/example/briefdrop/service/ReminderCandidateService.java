package com.example.briefdrop.service;

import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Short, read-only transactions that load the data the reminder sweep needs.
 *
 * <p>Keeping the fetch work here means the actual e-mail delivery can happen
 * outside any database transaction, while template/fields (and the form-field
 * reference on each submission) are already initialised.</p>
 */
@Service
public class ReminderCandidateService {

    private final ProjectRepository projectRepository;
    private final UploadedFileRepository uploadedFileRepository;

    public ReminderCandidateService(ProjectRepository projectRepository,
                                    UploadedFileRepository uploadedFileRepository) {
        this.projectRepository = projectRepository;
        this.uploadedFileRepository = uploadedFileRepository;
    }

    @Transactional(readOnly = true)
    public List<Project> findCandidates() {
        return projectRepository.findReminderCandidatesWithTemplateAndFields();
    }

    @Transactional(readOnly = true)
    public List<UploadedFile> findSubmissions(Long projectId) {
        return uploadedFileRepository.findByProjectIdWithFormField(projectId);
    }
}
