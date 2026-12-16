package com.example.briefdrop.controller;

import com.example.briefdrop.conversion.ConversionTooLargeException;
import com.example.briefdrop.conversion.ConvertedFileResult;
import com.example.briefdrop.conversion.DeterministicConversionService;
import com.example.briefdrop.conversion.FileConversionRouter;
import com.example.briefdrop.conversion.TargetFormatOption;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.StorageService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

/**
 * Authenticated, owner-only file conversion endpoint.
 *
 * <p>Every failure is a JSON {@code {"error": "..."}} body with the matching
 * HTTP status; a successful conversion streams the converted bytes back as an
 * attachment so the browser downloads it immediately.</p>
 */
@RestController
@RequestMapping("/app/projects/{projectId}/files/{fileId}")
public class FileConversionController {

    private final ProjectRepository projectRepository;
    private final UserRepository userRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final StorageService storageService;
    private final FileConversionRouter conversionRouter;
    private final DeterministicConversionService conversionService;

    public FileConversionController(ProjectRepository projectRepository,
                                    UserRepository userRepository,
                                    UploadedFileRepository uploadedFileRepository,
                                    StorageService storageService,
                                    FileConversionRouter conversionRouter,
                                    DeterministicConversionService conversionService) {
        this.projectRepository = projectRepository;
        this.userRepository = userRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.storageService = storageService;
        this.conversionRouter = conversionRouter;
        this.conversionService = conversionService;
    }

    @PostMapping("/convert")
    public ResponseEntity<?> convert(@PathVariable Long projectId,
                                     @PathVariable Long fileId,
                                     @RequestParam(required = false) String targetFormat,
                                     @RequestParam(required = false) String customInstruction,
                                     @AuthenticationPrincipal UserDetails principal) {
        if (principal == null) {
            return error(HttpStatus.UNAUTHORIZED, "Authentication is required.");
        }
        User user = userRepository.findByEmail(principal.getUsername()).orElse(null);
        if (user == null) {
            return error(HttpStatus.UNAUTHORIZED, "Authentication is required.");
        }

        // Ownership check: another user's project is reported as 404 (no IDOR oracle).
        if (projectRepository.findByIdAndUserId(projectId, user.getId()).isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "Project not found.");
        }

        UploadedFile file = uploadedFileRepository.findById(fileId).orElse(null);
        if (file == null
                || file.getProject() == null
                || !projectId.equals(file.getProject().getId())
                || file.getFilePath() == null
                || file.getFilePath().isBlank()) {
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
            return error(HttpStatus.PAYLOAD_TOO_LARGE,
                "File is too large to convert. Maximum size is "
                    + (DeterministicConversionService.MAX_INPUT_BYTES / (1024 * 1024)) + " MB.");
        }

        byte[] input;
        try {
            input = storageService.loadBytes(file.getFilePath());
        } catch (IOException e) {
            return error(HttpStatus.NOT_FOUND, "File could not be read.");
        }
        if (input.length > DeterministicConversionService.MAX_INPUT_BYTES) {
            return error(HttpStatus.PAYLOAD_TOO_LARGE,
                "File is too large to convert. Maximum size is "
                    + (DeterministicConversionService.MAX_INPUT_BYTES / (1024 * 1024)) + " MB.");
        }

        // customInstruction is accepted for forward compatibility with AI conversions;
        // deterministic targets ignore it.
        try {
            ConvertedFileResult result = conversionService.convert(
                sourceFilename, input, resolved.get().targetFormat());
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
