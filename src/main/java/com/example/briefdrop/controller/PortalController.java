package com.example.briefdrop.controller;

import com.example.briefdrop.config.CsrfSessionHelper;
import com.example.briefdrop.entity.*;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.service.AgentQueueService;
import com.example.briefdrop.service.AiLanguage;
import com.example.briefdrop.service.NotificationService;
import com.example.briefdrop.service.PortalRateLimiter;
import com.example.briefdrop.service.SanitizedMultipartFile;
import com.example.briefdrop.service.StorageService;
import com.example.briefdrop.service.SvgSanitizer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;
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
public class PortalController {

    private final ProjectRepository projectRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final StorageService storageService;
    private final AgentQueueService agentQueueService;
    private final NotificationService notificationService;
    private final PortalRateLimiter portalRateLimiter;
    private final SvgSanitizer svgSanitizer;

    private static final Set<String> DANGEROUS_EXTENSIONS = Set.of(
        ".html", ".htm", ".xhtml", ".js", ".mjs", ".exe", ".msi",
        ".bat", ".cmd", ".sh", ".ps1", ".php", ".jsp", ".jar", ".dll");

    private static final Set<String> DANGEROUS_MIME_TYPES = Set.of(
        "text/html", "application/xhtml+xml", "application/javascript",
        "text/javascript", "application/ecmascript", "text/ecmascript",
        "application/x-msdownload", "application/x-msdos-program", "application/x-sh",
        "application/x-bat", "application/x-php", "application/java-archive",
        "application/x-java-archive");

    public PortalController(ProjectRepository projectRepository, UploadedFileRepository uploadedFileRepository,
                            StorageService storageService, AgentQueueService agentQueueService,
                            NotificationService notificationService) {
        this(projectRepository, uploadedFileRepository, storageService, agentQueueService,
            notificationService, new PortalRateLimiter(), new SvgSanitizer());
    }

    @Autowired
    public PortalController(ProjectRepository projectRepository, UploadedFileRepository uploadedFileRepository,
                            StorageService storageService, AgentQueueService agentQueueService,
                            NotificationService notificationService, PortalRateLimiter portalRateLimiter,
                            SvgSanitizer svgSanitizer) {
        this.projectRepository = projectRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.storageService = storageService;
        this.agentQueueService = agentQueueService;
        this.notificationService = notificationService;
        this.portalRateLimiter = portalRateLimiter;
        this.svgSanitizer = svgSanitizer;
    }

    @GetMapping("/portal/{token}")
    public String portal(@PathVariable String token, Model model,
                         HttpServletRequest request, HttpServletResponse response) {
        return projectRepository.findByMagicToken(token)
            .map(project -> renderPortal(project, "/portal/" + token, model, request))
            .orElseGet(() -> invalidPortal(response));
    }

    /**
     * Short, human-friendly portal link (e.g. {@code /p/atlas-7k2m}). Resolves
     * the project by slug and reuses the exact same portal experience as the
     * legacy magic-token URL, including language switching and AI verification.
     */
    @GetMapping("/p/{slug}")
    public String shortPortal(@PathVariable String slug, Model model,
                              HttpServletRequest request, HttpServletResponse response) {
        return projectRepository.findBySlug(slug)
            .map(project -> renderPortal(project, "/p/" + slug, model, request))
            .orElseGet(() -> invalidPortal(response));
    }

    /**
     * Renders the clean "link expired" view for unknown or revoked portals while
     * returning a real 404 status so crawlers, monitoring and browsers do not
     * treat the page as a valid resource.
     */
    private String invalidPortal(HttpServletResponse response) {
        response.setStatus(HttpStatus.NOT_FOUND.value());
        return "portal-invalid";
    }

    private String renderPortal(Project project, String portalPath, Model model, HttpServletRequest request) {
        // Only valid portals render a POST form; invalid links must not create sessions.
        CsrfSessionHelper.ensureSessionAndCsrf(request);
        List<UploadedFile> existing = uploadedFileRepository.findByProjectId(project.getId());
        Map<Long, UploadedFile> existingMap = new LinkedHashMap<>();
        for (UploadedFile uf : existing) {
            if (uf.getFormField() != null) {
                existingMap.put(uf.getFormField().getId(), uf);
            }
        }

        List<FormField> fields = project.getTemplate().getFields();
        Map<Long, String> fieldStates = new LinkedHashMap<>();
        List<Map<String, Object>> aiItems = new java.util.ArrayList<>();
        for (FormField field : fields) {
            UploadedFile uf = existingMap.get(field.getId());
            String state = fieldState(project, uf);
            fieldStates.put(field.getId(), state);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("fieldId", field.getId());
            item.put("label", field.getLabel());
            item.put("status", state);
            item.put("feedback", uf == null ? null : uf.getAiFeedback());
            item.put("hasContent", hasContent(uf));
            aiItems.add(item);
        }

        model.addAttribute("project", project);
        model.addAttribute("agency", project.getUser());
        model.addAttribute("fields", fields);
        model.addAttribute("existing", existing);
        model.addAttribute("existingMap", existingMap);
        model.addAttribute("fieldStates", fieldStates);
        model.addAttribute("aiItems", aiItems);
        model.addAttribute("aiHasContent", aiItems.stream().anyMatch(i -> Boolean.TRUE.equals(i.get("hasContent"))));
        model.addAttribute("portalAction", portalPath);
        model.addAttribute("portalStatusUrl", portalPath + "/ai-status");

        int totalFields = fields.size();
        long completedFields = fields.stream()
            .filter(f -> {
                String state = fieldState(project, existingMap.get(f.getId()));
                return !"AWAITING".equals(state) && !"NEEDS_FIX".equals(state) && !"ERROR".equals(state);
            })
            .count();
        int completionPct = totalFields == 0 ? 0 : (int) Math.round((completedFields * 100.0) / totalFields);
        model.addAttribute("totalFields", totalFields);
        model.addAttribute("completedFields", completedFields);
        model.addAttribute("completionPct", completionPct);
        model.addAttribute("pendingAiCount",
            uploadedFileRepository.countByProjectIdAndAiStatus(project.getId(), "PENDING"));

        return "portal";
    }

    /**
     * Human-readable state for one checklist row. States are shared between the
     * server-rendered page and the JSON status endpoint so the polling script can
     * update badges without a reload.
     */
    private String fieldState(Project project, UploadedFile file) {
        if (file == null || !hasContent(file)) {
            return "AWAITING";
        }
        if (!project.isAiEnabled()) {
            return "PROVIDED";
        }
        String status = file.getAiStatus();
        if ("APPROVED".equals(status)) {
            return "APPROVED";
        }
        if ("NEEDS_FIX".equals(status)) {
            return "NEEDS_FIX";
        }
        if ("ERROR".equals(status)) {
            return "ERROR";
        }
        if ("DISABLED".equals(status)) {
            return "PROVIDED";
        }
        return "CHECKING";
    }

    private boolean hasContent(UploadedFile file) {
        if (file == null) {
            return false;
        }
        boolean hasFile = file.getFilePath() != null && !file.getFilePath().isBlank();
        boolean hasText = file.getTextValue() != null && !file.getTextValue().isBlank();
        return hasFile || hasText;
    }

    private Map<String, Object> buildStatusPayload(Project project) {
        List<FormField> fields = project.getTemplate().getFields();
        Map<Long, UploadedFile> byField = new LinkedHashMap<>();
        for (UploadedFile uf : uploadedFileRepository.findByProjectId(project.getId())) {
            if (uf.getFormField() != null) {
                byField.put(uf.getFormField().getId(), uf);
            }
        }

        List<Map<String, Object>> items = new java.util.ArrayList<>();
        int completed = 0;
        for (FormField field : fields) {
            UploadedFile uf = byField.get(field.getId());
            String state = fieldState(project, uf);
            boolean content = hasContent(uf);
            if (content && !"NEEDS_FIX".equals(state) && !"ERROR".equals(state)) {
                completed++;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("fieldId", field.getId());
            item.put("label", field.getLabel());
            item.put("status", state);
            item.put("feedback", uf == null ? null : uf.getAiFeedback());
            item.put("hasContent", content);
            items.add(item);
        }

        int total = fields.size();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("pendingCount",
            uploadedFileRepository.countByProjectIdAndAiStatus(project.getId(), "PENDING"));
        payload.put("totalFields", total);
        payload.put("completedFields", completed);
        payload.put("completionPct", total == 0 ? 0 : (int) Math.round((completed * 100.0) / total));
        payload.put("items", items);
        return payload;
    }

    @PostMapping("/portal/{token}")
    @Transactional
    public String upload(@PathVariable String token,
                         MultipartHttpServletRequest request,
                         RedirectAttributes redirect,
                         HttpServletResponse response) throws IOException {
        Project project = projectRepository.findByMagicToken(token).orElse(null);
        if (project == null) {
            response.setStatus(HttpStatus.NOT_FOUND.value());
            return "portal-invalid";
        }
        enforceRateLimit(request, "portal:" + token);
        return handleUpload(project, "/portal/" + token, request, redirect);
    }

    @PostMapping("/p/{slug}")
    @Transactional
    public String shortUpload(@PathVariable String slug,
                              MultipartHttpServletRequest request,
                              RedirectAttributes redirect,
                              HttpServletResponse response) throws IOException {
        Project project = projectRepository.findBySlug(slug).orElse(null);
        if (project == null) {
            response.setStatus(HttpStatus.NOT_FOUND.value());
            return "portal-invalid";
        }
        enforceRateLimit(request, "p:" + slug);
        return handleUpload(project, "/p/" + slug, request, redirect);
    }

    private void enforceRateLimit(HttpServletRequest request, String portalKey) {
        if (!portalRateLimiter.tryAcquire(clientIp(request), portalKey)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "Too many uploads from this address. Please wait a minute and try again.");
        }
    }

    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    private String handleUpload(Project project, String portalPath,
                                MultipartHttpServletRequest request,
                                RedirectAttributes redirect) throws IOException {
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
                        return "redirect:" + portalPath;
                    }
                }

                if (isDangerousUpload(uploaded)) {
                    redirect.addFlashAttribute("error",
                        "\"" + field.getLabel() + "\" has a file type that is not allowed for security reasons.");
                    return "redirect:" + portalPath;
                }

                if (field.getAllowedFileTypes() != null && !field.getAllowedFileTypes().isBlank()) {
                    String ext = extensionOf(uploaded.getOriginalFilename());
                    if (!isAllowedExtension(ext, field.getAllowedFileTypes())) {
                        redirect.addFlashAttribute("error",
                            "\"" + field.getLabel() + "\" has an unsupported file type. Allowed: "
                                + field.getAllowedFileTypes() + ".");
                        return "redirect:" + portalPath;
                    }
                }

                if (isSvgUpload(uploaded)) {
                    try {
                        byte[] sanitized = svgSanitizer.sanitize(uploaded.getBytes());
                        uploaded = new SanitizedMultipartFile(uploaded, sanitized);
                    } catch (IllegalArgumentException e) {
                        redirect.addFlashAttribute("error",
                            "\"" + field.getLabel() + "\" is not a valid SVG file.");
                        return "redirect:" + portalPath;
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
                    || "LONG_TEXT".equals(field.getFieldType())
                    || "PASSWORD".equals(field.getFieldType())
                    || "URL".equals(field.getFieldType())
                    || "NUMBER".equals(field.getFieldType())
                    || "EMAIL".equals(field.getFieldType())) {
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

        return "redirect:" + portalPath + "?success";
    }

    @GetMapping("/portal/{token}/ai-status")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> aiStatus(@PathVariable String token) {
        return projectRepository.findByMagicToken(token)
            .map(project -> ResponseEntity.ok(buildStatusPayload(project)))
            .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/p/{slug}/ai-status")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> shortAiStatus(@PathVariable String slug) {
        return projectRepository.findBySlug(slug)
            .map(project -> ResponseEntity.ok(buildStatusPayload(project)))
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

        // Supplying content only moves the project to the active intermediate
        // state. COMPLETED is reserved for the AI/agency approval flow
        // (BriefPackagerAgent) so the plan quota is not consumed early and
        // NEEDS_FIX projects keep receiving reminders.
        if (allRequiredProvided || !providedFieldIds.isEmpty()) {
            project.setStatus("IN_PROGRESS");
        } else {
            project.setStatus("PENDING");
        }
        projectRepository.save(project);
    }

    private boolean isDangerousUpload(MultipartFile uploaded) {
        String extension = extensionOf(uploaded.getOriginalFilename());
        if (DANGEROUS_EXTENSIONS.contains(extension)) {
            return true;
        }
        String contentType = uploaded.getContentType();
        if (contentType == null || contentType.isBlank()) {
            return false;
        }
        String mime = contentType.toLowerCase(Locale.ROOT).split(";")[0].trim();
        if (DANGEROUS_MIME_TYPES.contains(mime)) {
            return true;
        }
        return mime.contains("html") || mime.contains("javascript");
    }

    private boolean isSvgUpload(MultipartFile uploaded) {
        if (".svg".equals(extensionOf(uploaded.getOriginalFilename()))) {
            return true;
        }
        String contentType = uploaded.getContentType();
        if (contentType == null || contentType.isBlank()) {
            return false;
        }
        String mime = contentType.toLowerCase(Locale.ROOT).split(";")[0].trim();
        return "image/svg+xml".equals(mime);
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
