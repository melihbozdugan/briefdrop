package com.example.briefdrop.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

/**
 * One asynchronous AI-assisted file conversion request.
 *
 * <p>The worker claims jobs atomically through
 * {@code FileConversionJobRepository.claimPendingJob} and stores the produced
 * output object via {@code StorageService.storeBytes}. Monthly quota counts
 * PENDING, RUNNING and DONE rows, so a FAILED job never consumes quota.</p>
 */
@Entity
@Table(name = "file_conversion_jobs")
public class FileConversionJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne
    @JoinColumn(name = "project_id", nullable = false)
    private Project project;

    @ManyToOne
    @JoinColumn(name = "uploaded_file_id", nullable = false)
    private UploadedFile uploadedFile;

    @ManyToOne
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "source_filename", length = 300)
    private String sourceFilename;

    @Column(name = "target_format", nullable = false, length = 20)
    private String targetFormat;

    @Column(nullable = false, length = 20)
    private String status = "PENDING";

    @Column(nullable = false)
    private int attempts = 0;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts = 3;

    @Column(name = "next_run_at", nullable = false)
    private LocalDateTime nextRunAt = LocalDateTime.now();

    @Column(name = "custom_instruction", columnDefinition = "TEXT")
    private String customInstruction;

    @Column(name = "handwriting_hint", nullable = false)
    private boolean handwritingHint = false;

    @Column(name = "output_filename", length = 300)
    private String outputFilename;

    @Column(name = "output_storage_key", length = 500)
    private String outputStorageKey;

    @Column(name = "output_content_type", length = 150)
    private String outputContentType;

    @Column(name = "output_size")
    private Long outputSize;

    @Column(name = "warnings_json", columnDefinition = "TEXT")
    private String warningsJson;

    @Column(name = "verified_cell_count", nullable = false)
    private int verifiedCellCount = 0;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
        if (nextRunAt == null) {
            nextRunAt = now;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public FileConversionJob() {
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Project getProject() { return project; }
    public void setProject(Project project) { this.project = project; }
    public UploadedFile getUploadedFile() { return uploadedFile; }
    public void setUploadedFile(UploadedFile uploadedFile) { this.uploadedFile = uploadedFile; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getSourceFilename() { return sourceFilename; }
    public void setSourceFilename(String sourceFilename) { this.sourceFilename = sourceFilename; }
    public String getTargetFormat() { return targetFormat; }
    public void setTargetFormat(String targetFormat) { this.targetFormat = targetFormat; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getAttempts() { return attempts; }
    public void setAttempts(int attempts) { this.attempts = attempts; }
    public int getMaxAttempts() { return maxAttempts; }
    public void setMaxAttempts(int maxAttempts) { this.maxAttempts = maxAttempts; }
    public LocalDateTime getNextRunAt() { return nextRunAt; }
    public void setNextRunAt(LocalDateTime nextRunAt) { this.nextRunAt = nextRunAt; }
    public String getCustomInstruction() { return customInstruction; }
    public void setCustomInstruction(String customInstruction) { this.customInstruction = customInstruction; }
    public boolean isHandwritingHint() { return handwritingHint; }
    public void setHandwritingHint(boolean handwritingHint) { this.handwritingHint = handwritingHint; }
    public String getOutputFilename() { return outputFilename; }
    public void setOutputFilename(String outputFilename) { this.outputFilename = outputFilename; }
    public String getOutputStorageKey() { return outputStorageKey; }
    public void setOutputStorageKey(String outputStorageKey) { this.outputStorageKey = outputStorageKey; }
    public String getOutputContentType() { return outputContentType; }
    public void setOutputContentType(String outputContentType) { this.outputContentType = outputContentType; }
    public Long getOutputSize() { return outputSize; }
    public void setOutputSize(Long outputSize) { this.outputSize = outputSize; }
    public String getWarningsJson() { return warningsJson; }
    public void setWarningsJson(String warningsJson) { this.warningsJson = warningsJson; }
    public int getVerifiedCellCount() { return verifiedCellCount; }
    public void setVerifiedCellCount(int verifiedCellCount) { this.verifiedCellCount = verifiedCellCount; }
    public String getErrorMessage() { return errorMessage; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
}
