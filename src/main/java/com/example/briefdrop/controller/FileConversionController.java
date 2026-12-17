package com.example.briefdrop.controller;

import com.example.briefdrop.conversion.ConversionMode;
import com.example.briefdrop.conversion.ConversionQuotaExceededException;
import com.example.briefdrop.conversion.ConversionQuotaService;
import com.example.briefdrop.conversion.ConversionTooLargeException;
import com.example.briefdrop.conversion.ConversionWarning;
import com.example.briefdrop.conversion.ConvertedFileResult;
import com.example.briefdrop.conversion.DeterministicConversionService;
import com.example.briefdrop.conversion.FileConversionRouter;
import com.example.briefdrop.conversion.FileConversionWorker;
import com.example.briefdrop.conversion.TargetFormatOption;
import com.example.briefdrop.entity.FileConversionJob;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.FileConversionJobRepository;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.StorageService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Authenticated, owner-only file conversion endpoints.
 *
 * <p>Deterministic conversions stream the converted bytes back immediately as
 * an attachment. AI conversions enqueue an asynchronous job and answer 202
 * with its id; the client polls the status endpoint and downloads the finished
 * output from the download endpoint. Every failure is a JSON
 * {@code {"error": "..."}} body with the matching HTTP status.</p>
 */
@RestController
@RequestMapping("/app/projects/{projectId}/files/{fileId}")
public class FileConversionController {

    private final ProjectRepository projectRepository;
    private final UserRepository userRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final FileConversionJobRepository jobRepository;
    private final StorageService storageService;
    private final FileConversionRouter conversionRouter;
    private final DeterministicConversionService conversionService;
    private final ConversionQuotaService quotaService;
    private final FileConversionWorker conversionWorker;
    private final ObjectMapper objectMapper;
    private final int maxPdfPages;

    public FileConversionController(ProjectRepository projectRepository,
                                    UserRepository userRepository,
                                    UploadedFileRepository uploadedFileRepository,
                                    FileConversionJobRepository jobRepository,
                                    StorageService storageService,
                                    FileConversionRouter conversionRouter,
                                    DeterministicConversionService conversionService,
                                    ConversionQuotaService quotaService,
                                    FileConversionWorker conversionWorker,
                                    ObjectMapper objectMapper,
                                    @Value("${briefdrop.ai.conversion.max-pdf-pages:5}") int maxPdfPages) {
        this.projectRepository = projectRepository;
        this.userRepository = userRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.jobRepository = jobRepository;
        this.storageService = storageService;
        this.conversionRouter = conversionRouter;
        this.conversionService = conversionService;
        this.quotaService = quotaService;
        this.conversionWorker = conversionWorker;
        this.objectMapper = objectMapper;
        this.maxPdfPages = Math.max(1, maxPdfPages);
    }

    @PostMapping("/convert")
    public ResponseEntity<?> convert(@PathVariable Long projectId,
                                     @PathVariable Long fileId,
                                     @RequestParam(required = false) String targetFormat,
                                     @RequestParam(required = false) String customInstruction,
                                     @RequestParam(defaultValue = "false") boolean handwritingHint,
                                     @AuthenticationPrincipal UserDetails principal) {
        User user = currentUser(principal);
        if (user == null) {
            return error(HttpStatus.UNAUTHORIZED, "Authentication is required.");
        }

        // Ownership check: another user's project is reported as 404 (no IDOR oracle).
        Project project = projectRepository.findByIdAndUserId(projectId, user.getId()).orElse(null);
        if (project == null) {
            return error(HttpStatus.NOT_FOUND, "Project not found.");
        }

        UploadedFile file = findOwnedFile(projectId, fileId);
        if (file == null) {
            return error(HttpStatus.NOT_FOUND, "File not found.");
        }

        if (!storageService.exists(file.getFilePath())) {
            return error(HttpStatus.NOT_FOUND, "File not found.");
        }

        if (targetFormat == null || targetFormat.isBlank()) {
            return error(HttpStatus.BAD_REQUEST, "A target format is required.");
        }

        String sourceFilename = (file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank())
            ? file.getOriginalFilename()
            : file.getFilePath();

        Optional<TargetFormatOption> resolved = conversionRouter.resolve(sourceFilename, targetFormat);
        if (resolved.isEmpty()) {
            return error(HttpStatus.BAD_REQUEST,
                "Unsupported target format \"" + targetFormat + "\" for this file.");
        }

        if (file.getFileSize() != null && file.getFileSize() > DeterministicConversionService.MAX_INPUT_BYTES) {
            return tooLargeError();
        }

        byte[] input;
        try {
            input = storageService.loadBytes(file.getFilePath());
        } catch (IOException e) {
            return error(HttpStatus.NOT_FOUND, "File could not be read.");
        }
        if (input.length > DeterministicConversionService.MAX_INPUT_BYTES) {
            return tooLargeError();
        }

        TargetFormatOption option = resolved.get();
        if (option.mode() == ConversionMode.AI) {
            return enqueueAiConversion(user, project, file, sourceFilename, option.targetFormat(),
                customInstruction, handwritingHint, input);
        }

        try {
            ConvertedFileResult result = conversionService.convert(
                sourceFilename, input, option.targetFormat());
            String safeOutputName = sanitizeHeaderFilename(result.outputFilename());
            return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeOutputName + "\"")
                .header("X-Converted-Filename", safeOutputName)
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(result.bytes().length)
                .body(result.bytes());
        } catch (ConversionTooLargeException e) {
            return error(HttpStatus.PAYLOAD_TOO_LARGE, e.getMessage());
        } catch (IllegalArgumentException e) {
            String message = (e.getMessage() == null || e.getMessage().isBlank())
                ? "The file could not be converted."
                : e.getMessage();
            return error(HttpStatus.BAD_REQUEST, message);
        }
    }

    private ResponseEntity<?> enqueueAiConversion(User user, Project project, UploadedFile file,
                                                  String sourceFilename, String targetFormat,
                                                  String customInstruction, boolean handwritingHint,
                                                  byte[] input) {
        if ("pdf".equals(conversionRouter.extensionOf(sourceFilename))) {
            try {
                int pages = countPdfPages(input);
                if (pages > maxPdfPages) {
                    return error(HttpStatus.BAD_REQUEST,
                        "The PDF has " + pages + " pages; the AI conversion limit is " + maxPdfPages + " pages.");
                }
            } catch (IOException e) {
                return error(HttpStatus.BAD_REQUEST, "The PDF file could not be read.");
            }
        }

        try {
            boolean transactionActive = TransactionSynchronizationManager.isSynchronizationActive();
            FileConversionJob job = quotaService.enqueue(
                user, project, file, sourceFilename, targetFormat, customInstruction, handwritingHint);
            if (transactionActive) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        conversionWorker.triggerNow();
                    }
                });
            } else {
                // quotaService.enqueue committed its own transaction before returning.
                conversionWorker.triggerNow();
            }
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("jobId", job.getId());
            body.put("id", job.getId());
            body.put("status", job.getStatus());
            body.put("targetFormat", job.getTargetFormat());
            body.put("quotaUsed", quotaService.getUsedThisMonth(user.getId()));
            body.put("quotaLimit", quotaService.getMonthlyLimit(user));
            return ResponseEntity.status(HttpStatus.ACCEPTED)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body);
        } catch (ConversionQuotaExceededException e) {
            return error(HttpStatus.TOO_MANY_REQUESTS, e.getMessage());
        }
    }

    @GetMapping("/conversions/{jobId}")
    public ResponseEntity<?> status(@PathVariable Long projectId,
                                    @PathVariable Long fileId,
                                    @PathVariable Long jobId,
                                    @AuthenticationPrincipal UserDetails principal) {
        User user = currentUser(principal);
        if (user == null) {
            return error(HttpStatus.UNAUTHORIZED, "Authentication is required.");
        }
        if (projectRepository.findByIdAndUserId(projectId, user.getId()).isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "Project not found.");
        }
        if (findOwnedFile(projectId, fileId) == null) {
            return error(HttpStatus.NOT_FOUND, "File not found.");
        }
        FileConversionJob job = findOwnedJob(projectId, fileId, jobId);
        if (job == null) {
            return error(HttpStatus.NOT_FOUND, "Conversion job not found.");
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("jobId", job.getId());
        body.put("id", job.getId());
        body.put("status", job.getStatus());
        body.put("targetFormat", job.getTargetFormat());
        body.put("sourceFilename", job.getSourceFilename());
        body.put("outputFilename", job.getOutputFilename());
        body.put("error", job.getErrorMessage());
        body.put("warnings", parseWarnings(job.getWarningsJson()));
        body.put("verifiedCellCount", job.getVerifiedCellCount());
        body.put("createdAt", job.getCreatedAt() == null ? null : job.getCreatedAt().toString());
        body.put("completedAt", job.getCompletedAt() == null ? null : job.getCompletedAt().toString());
        body.put("quotaUsed", quotaService.getUsedThisMonth(user.getId()));
        body.put("quotaLimit", quotaService.getMonthlyLimit(user));
        if ("DONE".equals(job.getStatus())) {
            body.put("downloadUrl",
                "/app/projects/" + projectId + "/files/" + fileId + "/conversions/" + jobId + "/download");
        }
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_JSON)
            .body(body);
    }

    @GetMapping("/conversions/{jobId}/download")
    public ResponseEntity<?> download(@PathVariable Long projectId,
                                      @PathVariable Long fileId,
                                      @PathVariable Long jobId,
                                      @AuthenticationPrincipal UserDetails principal) {
        User user = currentUser(principal);
        if (user == null) {
            return error(HttpStatus.UNAUTHORIZED, "Authentication is required.");
        }
        if (projectRepository.findByIdAndUserId(projectId, user.getId()).isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "Project not found.");
        }
        if (findOwnedFile(projectId, fileId) == null) {
            return error(HttpStatus.NOT_FOUND, "File not found.");
        }
        FileConversionJob job = findOwnedJob(projectId, fileId, jobId);
        if (job == null) {
            return error(HttpStatus.NOT_FOUND, "Conversion job not found.");
        }
        if (!"DONE".equals(job.getStatus())
                || job.getOutputStorageKey() == null || job.getOutputStorageKey().isBlank()
                || !storageService.exists(job.getOutputStorageKey())) {
            return error(HttpStatus.NOT_FOUND, "Converted file is not ready.");
        }

        byte[] output;
        try {
            output = storageService.loadBytes(job.getOutputStorageKey());
        } catch (IOException e) {
            return error(HttpStatus.NOT_FOUND, "Converted file could not be read.");
        }
        String safeOutputName = sanitizeHeaderFilename(job.getOutputFilename());
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeOutputName + "\"")
            .header("X-Converted-Filename", safeOutputName)
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .contentLength(output.length)
            .body(output);
    }

    private User currentUser(UserDetails principal) {
        if (principal == null) {
            return null;
        }
        return userRepository.findByEmail(principal.getUsername()).orElse(null);
    }

    private UploadedFile findOwnedFile(Long projectId, Long fileId) {
        UploadedFile file = uploadedFileRepository.findById(fileId).orElse(null);
        if (file == null
                || file.getProject() == null
                || !projectId.equals(file.getProject().getId())
                || file.getFilePath() == null
                || file.getFilePath().isBlank()) {
            return null;
        }
        return file;
    }

    private FileConversionJob findOwnedJob(Long projectId, Long fileId, Long jobId) {
        FileConversionJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null
                || job.getProject() == null
                || !projectId.equals(job.getProject().getId())
                || job.getUploadedFile() == null
                || !fileId.equals(job.getUploadedFile().getId())) {
            return null;
        }
        return job;
    }

    private int countPdfPages(byte[] pdfBytes) throws IOException {
        try (PDDocument document = Loader.loadPDF(new RandomAccessReadBuffer(pdfBytes))) {
            return document.getNumberOfPages();
        }
    }

    private List<ConversionWarning> parseWarnings(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<ConversionWarning> warnings = objectMapper.readValue(json, new TypeReference<List<ConversionWarning>>() { });
            return warnings == null ? List.of() : warnings;
        } catch (IOException e) {
            return List.of();
        }
    }

    private ResponseEntity<Map<String, String>> tooLargeError() {
        return error(HttpStatus.PAYLOAD_TOO_LARGE,
            "File is too large to convert. Maximum size is "
                + (DeterministicConversionService.MAX_INPUT_BYTES / (1024 * 1024)) + " MB.");
    }

    private ResponseEntity<Map<String, String>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status)
            .contentType(MediaType.APPLICATION_JSON)
            .body(Map.of("error", message));
    }

    private String sanitizeHeaderFilename(String filename) {
        if (filename == null || filename.isBlank()) {
            return "converted";
        }
        String safe = filename
            .replace("\"", "")
            .replace("\r", "")
            .replace("\n", "")
            .replace("\\", "_")
            .replace("/", "_")
            .trim();
        return safe.isEmpty() ? "converted" : safe;
    }
}
