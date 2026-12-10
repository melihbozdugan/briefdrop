package com.example.briefdrop.controller;

import com.example.briefdrop.entity.*;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.service.AgentQueueService;
import com.example.briefdrop.service.AiLanguage;
import com.example.briefdrop.service.NotificationService;
import com.example.briefdrop.service.StorageService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Paths;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Controller
@RequestMapping("/portal")
public class PortalController {

    private final ProjectRepository projectRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final StorageService storageService;
    private final AgentQueueService agentQueueService;
    private final NotificationService notificationService;

    public PortalController(ProjectRepository projectRepository, UploadedFileRepository uploadedFileRepository,
                            StorageService storageService, AgentQueueService agentQueueService,
                            NotificationService notificationService) {
        this.projectRepository = projectRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.storageService = storageService;
        this.agentQueueService = agentQueueService;
        this.notificationService = notificationService;
    }

    @GetMapping("/{token}")
    public String portal(@PathVariable String token, Model model) {
        return projectRepository.findByMagicToken(token)
            .map(project -> {
                List<UploadedFile> existing = uploadedFileRepository.findByProjectId(project.getId());
                Map<Long, UploadedFile> existingMap = new LinkedHashMap<>();
                for (UploadedFile uf : existing) {
                    if (uf.getFormField() != null) {
                        existingMap.put(uf.getFormField().getId(), uf);
                    }
                }
                model.addAttribute("project", project);
                model.addAttribute("agency", project.getUser());
                model.addAttribute("fields", project.getTemplate().getFields());
                model.addAttribute("existing", existing);
                model.addAttribute("existingMap", existingMap);

                int totalFields = project.getTemplate().getFields().size();
                long completedFields = project.getTemplate().getFields().stream()
                    .filter(f -> existingMap.containsKey(f.getId())).count();
                int completionPct = totalFields == 0 ? 0 : (int) Math.round((completedFields * 100.0) / totalFields);
                model.addAttribute("totalFields", totalFields);
                model.addAttribute("completedFields", completedFields);
                model.addAttribute("completionPct", completionPct);
                model.addAttribute("pendingAiCount",
                    uploadedFileRepository.countByProjectIdAndAiStatus(project.getId(), "PENDING"));

                return "portal";
            })
            .orElse("portal-invalid");
    }

    @PostMapping("/{token}")
    public String upload(@PathVariable String token,
                         MultipartHttpServletRequest request,
                         RedirectAttributes redirect) throws IOException {
        Project project = projectRepository.findByMagicToken(token)
            .orElseThrow(() -> new IllegalArgumentException("Invalid link."));

        boolean aiEnabled = project.isAiEnabled();
        String language = AiLanguage.current();
        List<FormField> fields = project.getTemplate().getFields();
        boolean submitted = false;

        for (FormField field : fields) {
            if ("FILE".equals(field.getFieldType())) {
                MultipartFile uploaded = request.getFile("file_" + field.getId());
                if (uploaded == null || uploaded.isEmpty()) {
                    continue;
                }

                if (field.getMaxFileSizeMb() > 0) {
                    long maxBytes = field.getMaxFileSizeMb() * 1024L * 1024L;
                    if (uploaded.getSize() > maxBytes) {
                        redirect.addFlashAttribute("error",
                            "\"" + field.getLabel() + "\" exceeds the maximum allowed size of "
                                + field.getMaxFileSizeMb() + " MB.");
                        return "redirect:/portal/" + token;
                    }
                }

                if (field.getAllowedFileTypes() != null && !field.getAllowedFileTypes().isBlank()) {
                    String ext = extensionOf(uploaded.getOriginalFilename());
                    if (!isAllowedExtension(ext, field.getAllowedFileTypes())) {
                        redirect.addFlashAttribute("error",
                            "\"" + field.getLabel() + "\" has an unsupported file type. Allowed: "
                                + field.getAllowedFileTypes() + ".");
                        return "redirect:/portal/" + token;
                    }
                }

                String safeName = sanitizeFilename(uploaded.getOriginalFilename());
                String key = storageService.store(uploaded, safeName);

                UploadedFile uf = uploadedFileRepository
                    .findByProjectIdAndFormFieldId(project.getId(), field.getId())
                    .orElse(new UploadedFile());
                uf.setProject(project);
                uf.setFormField(field);
                uf.setFilePath(key);
                uf.setOriginalFilename(safeName);
                uf.setFileSize(uploaded.getSize());
                uf.setTextValue(null);
                resetAiState(uf, aiEnabled);
                UploadedFile savedFile = uploadedFileRepository.save(uf);
                if (aiEnabled) {
                    agentQueueService.enqueueVerifyFile(project, savedFile, language);
                }
                submitted = true;
            } else if ("TEXT".equals(field.getFieldType())
                    || "PASSWORD".equals(field.getFieldType())
                    || "URL".equals(field.getFieldType())
                    || "NUMBER".equals(field.getFieldType())) {
                String text = request.getParameter("text_" + field.getId());
                if (text != null && !text.isBlank()) {
                    UploadedFile uf = uploadedFileRepository
                        .findByProjectIdAndFormFieldId(project.getId(), field.getId())
                        .orElse(new UploadedFile());
                    uf.setProject(project);
                    uf.setFormField(field);
                    uf.setFilePath(null);
                    uf.setOriginalFilename(null);
                    uf.setFileSize(null);
                    uf.setTextValue(text.trim());
                    resetAiState(uf, aiEnabled);
                    UploadedFile savedFile = uploadedFileRepository.save(uf);
                    if (aiEnabled) {
                        agentQueueService.enqueueVerifyFile(project, savedFile, language);
                    }
                    submitted = true;
                }
            }
        }

        updateStatus(project, fields);

        if (submitted) {
            String client = (project.getClientName() != null && !project.getClientName().isBlank())
                ? project.getClientName().trim()
                : "Your client";
            notificationService.notify(project.getUser(), project, "SUBMISSION", "New client submission",
                client + " submitted content for \"" + project.getName() + "\".",
                "/app/projects/" + project.getId());
        }

        return "redirect:/portal/" + token + "?success";
    }

    @GetMapping("/{token}/ai-status")
    @ResponseBody
    public ResponseEntity<Map<String, Long>> aiStatus(@PathVariable String token) {
        return projectRepository.findByMagicToken(token)
            .map(project -> ResponseEntity.ok(Map.of("pendingCount",
                uploadedFileRepository.countByProjectIdAndAiStatus(project.getId(), "PENDING"))))
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private void resetAiState(UploadedFile uf, boolean aiEnabled) {
        uf.setAiStatus(aiEnabled ? "PENDING" : "DISABLED");
        uf.setAiFeedback(null);
        uf.setVerifiedAt(null);
    }

    private void updateStatus(Project project, List<FormField> fields) {        Set<Long> providedFieldIds = new HashSet<>();
        for (UploadedFile uf : uploadedFileRepository.findByProjectId(project.getId())) {
            if (uf.getFormField() == null) {
                continue;
            }
            boolean hasFile = uf.getFilePath() != null && !uf.getFilePath().isBlank();
            boolean hasText = uf.getTextValue() != null && !uf.getTextValue().isBlank();
            if (hasFile || hasText) {
                providedFieldIds.add(uf.getFormField().getId());
            }
        }

        boolean allRequiredProvided = fields.stream()
            .filter(FormField::isRequired)
            .allMatch(f -> providedFieldIds.contains(f.getId()));

        if (allRequiredProvided) {
            project.setStatus("COMPLETED");
        } else if (!providedFieldIds.isEmpty()) {
            project.setStatus("IN_PROGRESS");
        } else {
            project.setStatus("PENDING");
        }
        projectRepository.save(project);
    }

    private String extensionOf(String originalFilename) {
        if (originalFilename == null) {
            return "";
        }
        int dot = originalFilename.lastIndexOf('.');
        if (dot < 0 || dot == originalFilename.length() - 1) {
            return "";
        }
        return originalFilename.substring(dot).toLowerCase(Locale.ROOT);
    }

    private boolean isAllowedExtension(String ext, String allowedFileTypes) {
        if (ext.isEmpty()) {
            return false;
        }
        String normalizedExt = ext.startsWith(".") ? ext : "." + ext;
        for (String raw : allowedFileTypes.split(",")) {
            String candidate = raw.trim().toLowerCase(Locale.ROOT);
            if (candidate.isEmpty()) {
                continue;
            }
            if (!candidate.startsWith(".")) {
                candidate = "." + candidate;
            }
            if (candidate.equals(normalizedExt)) {
                return true;
            }
        }
        return false;
    }

    private String sanitizeFilename(String originalFilename) {
        String name = originalFilename == null ? "" : originalFilename;
        try {
            name = Paths.get(name).getFileName().toString();
        } catch (InvalidPathException e) {
            int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
            name = slash >= 0 ? name.substring(slash + 1) : name;
        }
        name = name.replace('\u0000', '_').replaceAll("[^a-zA-Z0-9._-]", "_");
        if (name.isBlank() || name.equals(".") || name.equals("..")) {
            name = "upload";
        }
        return name;
    }
}
