package com.example.briefdrop.controller;

import com.example.briefdrop.conversion.ConversionQuotaService;
import com.example.briefdrop.conversion.ConversionWarning;
import com.example.briefdrop.entity.FileConversionJob;
import com.example.briefdrop.entity.Plan;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.*;
import com.example.briefdrop.service.AgentQueueService;
import com.example.briefdrop.service.AiLanguage;
import com.example.briefdrop.service.BriefPackagerAgent;
import com.example.briefdrop.service.ChaserAgent;
import com.example.briefdrop.service.LimitService;
import com.example.briefdrop.service.ProjectDeletionService;
import com.example.briefdrop.service.ProjectSlugService;
import com.example.briefdrop.service.ProjectOverviewService;
import com.example.briefdrop.service.StorageService;
import com.example.briefdrop.service.VerifierAgent;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Controller
@RequestMapping("/app/projects")
public class ProjectController {

    private static final long MAX_ZIP_BYTES = 250L * 1024L * 1024L;
    private static final List<String> VALID_FIELD_TYPES = List.of(
        "TEXT", "LONG_TEXT", "FILE", "PASSWORD", "URL", "NUMBER", "EMAIL");
    private static final int MIN_FILE_SIZE_MB = 1;
    private static final int MAX_FILE_SIZE_MB = 500;

    private final ProjectRepository projectRepository;
    private final TemplateRepository templateRepository;
    private final UserRepository userRepository;
    private final LimitService limitService;
    private final UploadedFileRepository uploadedFileRepository;
    private final StorageService storageService;
    private final AgentLogRepository agentLogRepository;
    private final VerifierAgent verifierAgent;
    private final ChaserAgent chaserAgent;
    private final BriefPackagerAgent briefPackagerAgent;
    private final AgentQueueService agentQueueService;
    private final ProjectDeletionService projectDeletionService;
    private final ProjectSlugService projectSlugService;
    private final ProjectOverviewService projectOverviewService;
    private final ConversionQuotaService conversionQuotaService;
    private final FileConversionJobRepository fileConversionJobRepository;
    private final MessageSource messageSource;
    private final ObjectMapper objectMapper;

    public ProjectController(ProjectRepository projectRepository, TemplateRepository templateRepository,
                             UserRepository userRepository, LimitService limitService,
                             UploadedFileRepository uploadedFileRepository, StorageService storageService,
                             AgentLogRepository agentLogRepository, VerifierAgent verifierAgent,
                             ChaserAgent chaserAgent, BriefPackagerAgent briefPackagerAgent,
                             AgentQueueService agentQueueService, ProjectDeletionService projectDeletionService,
                             ProjectSlugService projectSlugService, ProjectOverviewService projectOverviewService,
                             ConversionQuotaService conversionQuotaService,
                             FileConversionJobRepository fileConversionJobRepository,
                             MessageSource messageSource,
                             ObjectMapper objectMapper) {
        this.projectRepository = projectRepository;
        this.templateRepository = templateRepository;
        this.userRepository = userRepository;
        this.limitService = limitService;
        this.uploadedFileRepository = uploadedFileRepository;
        this.storageService = storageService;
        this.agentLogRepository = agentLogRepository;
        this.verifierAgent = verifierAgent;
        this.chaserAgent = chaserAgent;
        this.briefPackagerAgent = briefPackagerAgent;
        this.agentQueueService = agentQueueService;
        this.projectDeletionService = projectDeletionService;
        this.projectSlugService = projectSlugService;
        this.projectOverviewService = projectOverviewService;
        this.conversionQuotaService = conversionQuotaService;
        this.fileConversionJobRepository = fileConversionJobRepository;
        this.messageSource = messageSource;
        this.objectMapper = objectMapper;
    }

    @GetMapping
    public String list(@AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        List<Project> projects = projectRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        model.addAttribute("projects", projects);
        model.addAttribute("projectRows", projectOverviewService.buildRows(user.getId()));
        model.addAttribute("templates", templateRepository.findAccessibleNonAdhoc(user.getId()));
        model.addAttribute("user", user);
        model.addAttribute("canCreateProject", limitService.canCreateProject(user));
        return "projects";
    }

    @GetMapping("/new")
    public String createForm(@AuthenticationPrincipal UserDetails principal, Model model,
                             RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        if (!limitService.canCreateProject(user)) {
            redirect.addFlashAttribute("error",
                    messageSource.getMessage("proj.limitError", null, LocaleContextHolder.getLocale()));
            return "redirect:/app/projects";
        }
        List<Template> templates = templateRepository.findAccessibleNonAdhoc(user.getId());
        model.addAttribute("templates", templates);
        model.addAttribute("user", user);
        return "project-form";
    }

    @PostMapping("/new")
    public String customizeForm(@AuthenticationPrincipal UserDetails principal,
                                @RequestParam String name,
                                @RequestParam(required = false) String templateId,
                                @RequestParam(required = false) String clientName,
                                @RequestParam(required = false) String clientEmail,
                                @RequestParam(required = false) String clientNote,
                                @RequestParam(defaultValue = "false") boolean autoChaseEmail,
                                @RequestParam(name = "aiEnabled", required = false) String[] aiEnabledParam,
                                Model model,
                                RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        boolean aiEnabled = resolveBooleanFlag(aiEnabledParam, true);

        if (!limitService.canCreateProject(user)) {
            redirect.addFlashAttribute("error",
                    messageSource.getMessage("proj.limitError", null, LocaleContextHolder.getLocale()));
            return "redirect:/app/projects";
        }

        List<FormField> fields = null;
        if (templateId != null && !templateId.isBlank() && !"CUSTOM".equalsIgnoreCase(templateId)) {
            Long selectedId;
            try {
                selectedId = Long.parseLong(templateId);
            } catch (NumberFormatException e) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            }
            Template template = templateRepository.findAccessibleById(selectedId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
            fields = template.getFields();
        }
        if (fields == null || fields.isEmpty()) {
            fields = new java.util.ArrayList<>();
            fields.add(newFormField("", "TEXT", "", "", null, 10, true));
        }

        model.addAttribute("name", name);
        model.addAttribute("clientName", clientName);
        model.addAttribute("clientEmail", clientEmail);
        model.addAttribute("clientNote", clientNote);
        model.addAttribute("autoChaseEmail", autoChaseEmail);
        model.addAttribute("aiEnabled", aiEnabled);
        model.addAttribute("templateId", templateId);
        model.addAttribute("fields", fields);
        model.addAttribute("user", user);
        return "project-customize";
    }

    @PostMapping("/create")
    @Transactional
    public String create(@AuthenticationPrincipal UserDetails principal,
                         @RequestParam String name,
                         @RequestParam(required = false) String templateId,
                         @RequestParam(required = false) String dueDate,
                         @RequestParam(required = false) String clientName,
                         @RequestParam(required = false) String clientEmail,
                         @RequestParam(required = false) String clientNote,
                         @RequestParam(defaultValue = "false") boolean autoChaseEmail,
                         @RequestParam(name = "aiEnabled", required = false) String[] aiEnabledParam,
                         @RequestParam(required = false) String[] fieldLabel,
                         @RequestParam(required = false) String[] fieldType,
                         @RequestParam(required = false) String[] fieldDesc,
                         @RequestParam(required = false) String[] fieldPlaceholder,
                         @RequestParam(required = false) String[] fieldMaxSize,
                         @RequestParam(required = false) String[] fieldRequired,
                         @RequestParam(defaultValue = "false") boolean saveAsTemplate,
                         @RequestParam(required = false) String customTemplateName,
                         HttpServletRequest request,
                         Model model,
                         RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        boolean aiEnabled = resolveBooleanFlag(aiEnabledParam, true);
        String[] fieldFileTypes = request.getParameterValues("fieldFileTypes");
        // Lock the owner row so two concurrent create requests cannot both pass
        // the plan-limit check and over-book the quota.
        user = userRepository.findByIdForUpdate(user.getId()).orElseThrow();

        String validationError = validateProjectInput(name, clientName, clientEmail, customTemplateName);
        if (validationError != null) {
            redirect.addFlashAttribute("error", validationError);
            return "redirect:/app/projects";
        }

        if (!limitService.canCreateProject(user)) {
            redirect.addFlashAttribute("error",
                    messageSource.getMessage("proj.limitError", null, LocaleContextHolder.getLocale()));
            return "redirect:/app/projects";
        }

        java.time.LocalDate parsedDueDate = parseDueDate(dueDate);
        if (parsedDueDate == null && dueDate != null && !dueDate.isBlank()) {
            redirect.addFlashAttribute("error",
                    messageSource.getMessage("proj.invalidDueDate", null, LocaleContextHolder.getLocale()));
            return "redirect:/app/projects";
        }

        List<FormField> fields;
        if (fieldLabel != null) {
            fields = buildFields(fieldLabel, fieldType, fieldDesc, fieldPlaceholder,
                fieldMaxSize, fieldFileTypes, fieldRequired, null);
        } else if (templateId != null && !templateId.isBlank()
                && !"CUSTOM".equalsIgnoreCase(templateId) && !"BLANK".equalsIgnoreCase(templateId)) {
            fields = copyTemplateFields(templateId, user);
        } else {
            // "Blank brief": one generic text field so the project is usable immediately.
            fields = new java.util.ArrayList<>();
            String blankLabel = messageSource.getMessage("proj.blankFieldLabel", null,
                LocaleContextHolder.getLocale());
            fields.add(newFormField(blankLabel, "TEXT", "", "", null, 10, true));
        }

        boolean hasValidField = fields.stream()
            .anyMatch(f -> f.getLabel() != null && !f.getLabel().isBlank());
        if (!hasValidField) {
            if (fields.isEmpty()) {
                fields.add(newFormField("", "TEXT", "", "", null, 10, true));
            }
            model.addAttribute("error", "Add at least one field with a label before creating the project.");
            model.addAttribute("name", name);
            model.addAttribute("clientName", clientName);
            model.addAttribute("clientEmail", clientEmail);
            model.addAttribute("clientNote", clientNote);
            model.addAttribute("autoChaseEmail", autoChaseEmail);
            model.addAttribute("aiEnabled", aiEnabled);
            model.addAttribute("fields", fields);
            model.addAttribute("user", user);
            return "project-customize";
        }

        Template template = new Template();
        template.setUser(user);
        template.setDefault(false);
        template.setAdhoc(!saveAsTemplate);
        String templateName = (saveAsTemplate && customTemplateName != null && !customTemplateName.isBlank())
            ? customTemplateName.trim()
            : name + " Checklist";
        template.setName(templateName);

        for (FormField field : fields) {
            field.setTemplate(template);
            template.getFields().add(field);
        }
        templateRepository.save(template);

        Project project = new Project();
        project.setUser(user);
        project.setTemplate(template);
        project.setName(name);
        if (clientName != null && !clientName.isBlank()) {
            project.setClientName(clientName.trim());
        }
        if (clientEmail != null && !clientEmail.isBlank()) {
            project.setClientEmail(clientEmail.trim());
        }
        project.setClientNote((clientNote != null && !clientNote.isBlank()) ? clientNote.trim() : null);
        project.setDueDate(parsedDueDate);
        project.setAiEnabled(aiEnabled);
        project.setAutoChaseEmail(aiEnabled && autoChaseEmail);
        projectSlugService.assignSlugIfMissing(project);
        projectRepository.save(project);

        // Automatic reminders are driven by AutoReminderScheduler now; creating
        // legacy reminder rows here only produced dead queue entries.
        redirect.addFlashAttribute("success",
                messageSource.getMessage("proj.created", null, LocaleContextHolder.getLocale()));
        return "redirect:/app/projects/" + project.getId() + "/fields?setup=true";
    }

    /**
     * Resolves checkbox-style flags that may arrive as a hidden fallback plus the
     * checked checkbox (duplicate parameters or a single comma-joined value).
     * The last meaningful value wins; missing/blank input uses the default.
     */
    private boolean resolveBooleanFlag(String[] values, boolean defaultValue) {
        if (values == null || values.length == 0) {
            return defaultValue;
        }
        for (int i = values.length - 1; i >= 0; i--) {
            String value = values[i];
            if (value == null) {
                continue;
            }
            String[] parts = value.split(",");
            for (int j = parts.length - 1; j >= 0; j--) {
                String token = parts[j].trim();
                if (token.isEmpty()) {
                    continue;
                }
                if ("true".equalsIgnoreCase(token) || "on".equalsIgnoreCase(token) || "1".equals(token)) {
                    return true;
                }
                if ("false".equalsIgnoreCase(token) || "off".equalsIgnoreCase(token) || "0".equals(token)) {
                    return false;
                }
            }
        }
        return defaultValue;
    }

    /** Parses an ISO date coming from the modal; blank means "no due date". */
    private java.time.LocalDate parseDueDate(String dueDate) {
        if (dueDate == null || dueDate.isBlank()) {
            return null;
        }
        try {
            return java.time.LocalDate.parse(dueDate.trim());
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    /** Copies the selected template's fields into a fresh, user-owned template. */
    private List<FormField> copyTemplateFields(String templateId, User user) {
        Long selectedId;
        try {
            selectedId = Long.parseLong(templateId.trim());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        Template source = templateRepository.findAccessibleById(selectedId, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        List<FormField> copies = new java.util.ArrayList<>();
        for (FormField field : source.getFields()) {
            FormField copy = newFormField(field.getLabel(), field.getFieldType(), field.getDescription(),
                field.getPlaceholderText(), field.getAllowedFileTypes(), field.getMaxFileSizeMb(),
                field.isRequired());
            copy.setMaxCount(field.getMaxCount());
            copy.setSortOrder(field.getSortOrder());
            copies.add(copy);
        }
        return copies;
    }

    private List<FormField> buildFields(String[] fieldLabel, String[] fieldType, String[] fieldDesc,
                                        String[] fieldPlaceholder, String[] fieldMaxSize,
                                        String[] fieldFileTypes, String[] fieldRequired,
                                        Template template) {
        List<FormField> fields = new java.util.ArrayList<>();
        if (fieldLabel == null) {
            return fields;
        }
        for (int i = 0; i < fieldLabel.length; i++) {
            String label = fieldLabel[i] != null ? fieldLabel[i].trim() : "";
            String type = fieldType != null && i < fieldType.length ? fieldType[i] : "TEXT";
            String description = fieldDesc != null && i < fieldDesc.length ? fieldDesc[i] : "";
            String placeholder = fieldPlaceholder != null && i < fieldPlaceholder.length ? fieldPlaceholder[i] : "";
            String fileTypes = fieldFileTypes != null && i < fieldFileTypes.length ? fieldFileTypes[i] : null;
            int maxSize = 10;
            if (fieldMaxSize != null && i < fieldMaxSize.length && !fieldMaxSize[i].isBlank()) {
                try {
                    maxSize = Integer.parseInt(fieldMaxSize[i]);
                } catch (NumberFormatException ignored) {
                    maxSize = 10;
                }
            }
            boolean required = fieldRequired == null || i >= fieldRequired.length
                || Boolean.parseBoolean(fieldRequired[i]);
            FormField field = newFormField(label, type, description, placeholder, fileTypes, maxSize, required);
            field.setSortOrder(i);
            field.setTemplate(template);
            fields.add(field);
        }
        return fields;
    }

    private String validateProjectInput(String name, String clientName, String clientEmail,
                                        String customTemplateName) {
        if (name == null || name.isBlank()) {
            return "Project name is required.";
        }
        if (name.trim().length() > 300) {
            return "Project name must be at most 300 characters.";
        }
        if (clientName != null && clientName.trim().length() > 150) {
            return "Client name must be at most 150 characters.";
        }
        if (clientEmail != null && !clientEmail.isBlank()) {
            String email = clientEmail.trim();
            if (email.length() > 255) {
                return "Client email must be at most 255 characters.";
            }
            if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
                return "Please enter a valid client email address.";
            }
        }
        if (customTemplateName != null && customTemplateName.trim().length() > 200) {
            return "Template name must be at most 200 characters.";
        }
        return null;
    }

    private FormField newFormField(String label, String type, String description, String placeholder,
                                   String fileTypes, int maxSize, boolean required) {
        FormField field = new FormField();
        field.setLabel(label);
        field.setFieldType(type != null && !type.isBlank() ? type : "TEXT");
        field.setDescription(description);
        field.setPlaceholderText(placeholder);
        field.setAllowedFileTypes(fileTypes);
        field.setMaxFileSizeMb(maxSize);
        field.setMaxCount(1);
        field.setRequired(required);
        return field;
    }

    @GetMapping("/{id}/link")
    public String showLink(@PathVariable Long id, @AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        String portalUrl = ServletUriComponentsBuilder.fromCurrentContextPath()
            .path("/portal/")
            .path(project.getMagicToken())
            .toUriString();
        model.addAttribute("project", project);
        model.addAttribute("portalUrl", portalUrl);
        model.addAttribute("user", user);
        return "project-link";
    }

    /**
     * Per-project brief field editor. Ownership is enforced with
     * {@code findByIdAndUserId}; another user's project id simply 404s.
     */
    @GetMapping("/{id}/fields")
    @Transactional(readOnly = true)
    public String fieldsForm(@PathVariable Long id,
                             @RequestParam(defaultValue = "false") boolean setup,
                             @AuthenticationPrincipal UserDetails principal,
                             Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        List<FormField> fields = project.getTemplate() == null
            ? List.of()
            : new java.util.ArrayList<>(project.getTemplate().getFields());

        Map<Long, Integer> uploadCounts = fieldUploadCounts(project.getId());

        model.addAttribute("project", project);
        model.addAttribute("fields", fields);
        model.addAttribute("fieldUploadCounts", uploadCounts);
        model.addAttribute("fieldTypes", VALID_FIELD_TYPES);
        model.addAttribute("setup", setup);
        model.addAttribute("user", user);
        return "project-fields";
    }

    /**
     * Saves the project-specific brief fields. Existing fields are updated in
     * place (so uploaded files keep their FK), new rows are inserted and only
     * fields without client uploads are removed. A legacy project still bound
     * to a shared/system template is first detached into an ad-hoc copy.
     */
    @PostMapping("/{id}/fields")
    @Transactional
    public String saveFields(@PathVariable Long id,
                             @RequestParam(required = false) String[] fieldId,
                             @RequestParam(required = false) String[] fieldLabel,
                             @RequestParam(required = false) String[] fieldType,
                             @RequestParam(required = false) String[] fieldDesc,
                             @RequestParam(required = false) String[] fieldRequired,
                             @RequestParam(required = false) String[] fieldMaxSize,
                             @RequestParam(defaultValue = "false") boolean setup,
                             @AuthenticationPrincipal UserDetails principal,
                             HttpServletRequest request,
                             RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        String[] fieldFileTypes = request.getParameterValues("fieldFileTypes");
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        boolean hasLabel = false;
        if (fieldLabel != null) {
            for (String label : fieldLabel) {
                if (label != null && !label.isBlank()) {
                    hasLabel = true;
                    break;
                }
            }
        }
        if (!hasLabel) {
            redirect.addFlashAttribute("error",
                messageSource.getMessage("proj.fields.validation", null, LocaleContextHolder.getLocale()));
            return fieldsRedirect(id, setup);
        }

        Template template = project.getTemplate();
        if (template == null) {
            template = new Template();
            template.setUser(project.getUser());
            template.setName(detachedTemplateName(project));
            template.setDefault(false);
            template.setAdhoc(true);
            project.setTemplate(template);
        }

        List<UploadedFile> uploads = uploadedFileRepository.findByProjectIdWithFormField(project.getId());

        // Legacy projects may still point at a shared system/user template.
        // Move them onto a private ad-hoc copy before any edit so the library
        // template and other projects are never touched.
        Map<Long, FormField> remapped = new java.util.HashMap<>();
        if (!template.isAdhoc()) {
            Template copy = new Template();
            copy.setUser(project.getUser());
            copy.setName(detachedTemplateName(project));
            copy.setDefault(false);
            copy.setAdhoc(true);
            for (FormField source : template.getFields()) {
                FormField clone = newFormField(source.getLabel(), source.getFieldType(),
                    source.getDescription(), source.getPlaceholderText(), source.getAllowedFileTypes(),
                    source.getMaxFileSizeMb(), source.isRequired());
                clone.setMaxCount(source.getMaxCount());
                clone.setSortOrder(source.getSortOrder());
                clone.setTemplate(copy);
                copy.getFields().add(clone);
                if (source.getId() != null) {
                    remapped.put(source.getId(), clone);
                }
            }
            // Persist the copy first so the new field ids exist before uploads
            // are re-pointed at them.
            templateRepository.saveAndFlush(copy);
            for (UploadedFile upload : uploads) {
                if (upload.getFormField() != null) {
                    FormField replacement = remapped.get(upload.getFormField().getId());
                    if (replacement != null) {
                        upload.setFormField(replacement);
                    }
                }
            }
            project.setTemplate(copy);
            template = copy;
        }

        Map<Long, Integer> uploadCounts = new java.util.HashMap<>();
        for (UploadedFile upload : uploads) {
            if (upload.getFormField() != null && upload.getFormField().getId() != null) {
                uploadCounts.merge(upload.getFormField().getId(), 1, Integer::sum);
            }
        }

        Set<FormField> kept = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        int sortOrder = 0;
        if (fieldLabel != null) {
            for (int i = 0; i < fieldLabel.length; i++) {
                String label = fieldLabel[i] == null ? "" : fieldLabel[i].trim();
                if (label.isEmpty()) {
                    continue;
                }

                Long submittedId = parseLongOrNull(arrayAt(fieldId, i));
                FormField target = null;
                if (submittedId != null) {
                    target = remapped.get(submittedId);
                    if (target == null) {
                        target = findField(template, submittedId);
                    }
                }
                if (target == null) {
                    target = new FormField();
                    target.setTemplate(template);
                    target.setMaxCount(1);
                    template.getFields().add(target);
                }

                target.setLabel(truncate(label, 200));
                target.setFieldType(normalizeFieldType(arrayAt(fieldType, i)));
                target.setDescription(truncate(arrayAt(fieldDesc, i), 500));
                target.setRequired(parseRequired(arrayAt(fieldRequired, i)));
                target.setMaxFileSizeMb(parseBoundedInt(arrayAt(fieldMaxSize, i)));
                target.setAllowedFileTypes(truncate(arrayAt(fieldFileTypes, i), 300));
                target.setSortOrder(sortOrder++);
                kept.add(target);
            }
        }

        boolean blockedDeletion = false;
        for (FormField existing : new java.util.ArrayList<>(template.getFields())) {
            if (kept.contains(existing)) {
                continue;
            }
            int uploadCount = existing.getId() == null
                ? 0
                : uploadCounts.getOrDefault(existing.getId(), 0);
            if (uploadCount > 0) {
                // Never let a field with client submissions hit the FK
                // constraint (HTTP 500); keep it and tell the owner why.
                existing.setSortOrder(sortOrder++);
                blockedDeletion = true;
            } else {
                template.getFields().remove(existing);
            }
        }

        templateRepository.saveAndFlush(template);

        if (setup) {
            redirect.addFlashAttribute("success",
                messageSource.getMessage("proj.fields.savedSetup", null, LocaleContextHolder.getLocale()));
            return "redirect:/app/projects/" + id + "/link";
        }

        redirect.addFlashAttribute("success",
            messageSource.getMessage("proj.fields.saved", null, LocaleContextHolder.getLocale()));
        if (blockedDeletion) {
            redirect.addFlashAttribute("warning",
                messageSource.getMessage("proj.fields.deleteBlocked", null, LocaleContextHolder.getLocale()));
        }
        return "redirect:/app/projects/" + id;
    }

    private String fieldsRedirect(Long id, boolean setup) {
        return "redirect:/app/projects/" + id + "/fields" + (setup ? "?setup=true" : "");
    }

    private Map<Long, Integer> fieldUploadCounts(Long projectId) {
        Map<Long, Integer> counts = new java.util.HashMap<>();
        for (UploadedFile file : uploadedFileRepository.findByProjectIdWithFormField(projectId)) {
            if (file.getFormField() != null && file.getFormField().getId() != null) {
                counts.merge(file.getFormField().getId(), 1, Integer::sum);
            }
        }
        return counts;
    }

    private FormField findField(Template template, Long fieldId) {
        for (FormField field : template.getFields()) {
            if (fieldId.equals(field.getId())) {
                return field;
            }
        }
        return null;
    }

    private String detachedTemplateName(Project project) {
        String base = project.getName() == null ? "Project" : project.getName().trim();
        if (base.isEmpty()) {
            base = "Project";
        }
        String suffix = " Checklist";
        int maxBase = 200 - suffix.length();
        if (base.length() > maxBase) {
            base = base.substring(0, maxBase);
        }
        return base + suffix;
    }

    private String arrayAt(String[] values, int index) {
        return values != null && index < values.length ? values[index] : null;
    }

    private Long parseLongOrNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String normalizeFieldType(String candidate) {
        if (candidate == null) {
            return "TEXT";
        }
        String normalized = candidate.trim().toUpperCase(Locale.ROOT);
        return VALID_FIELD_TYPES.contains(normalized) ? normalized : "TEXT";
    }

    private boolean parseRequired(String value) {
        return value == null || value.isBlank() || Boolean.parseBoolean(value.trim());
    }

    private int parseBoundedInt(String value) {
        if (value == null || value.isBlank()) {
            return 10;
        }
        try {
            int parsed = Integer.parseInt(value.trim());
            return Math.max(MIN_FILE_SIZE_MB, Math.min(MAX_FILE_SIZE_MB, parsed));
        } catch (NumberFormatException e) {
            return 10;
        }
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > maxLength ? trimmed.substring(0, maxLength) : trimmed;
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, @AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        List<UploadedFile> files = uploadedFileRepository.findByProjectId(project.getId());

        // Guarantee the short link exists before rendering preview/share actions.
        if (project.getSlug() == null || project.getSlug().isBlank()) {
            projectSlugService.assignSlugIfMissing(project);
            projectRepository.save(project);
        }

        // One pass over the uploads: group them per checklist field and derive the
        // row state, so the template never has to scan the file list per row.
        Map<Long, List<UploadedFile>> filesByField = new LinkedHashMap<>();
        for (UploadedFile file : files) {
            if (file.getFormField() != null && file.getFormField().getId() != null) {
                filesByField.computeIfAbsent(file.getFormField().getId(), key -> new java.util.ArrayList<>())
                    .add(file);
            }
        }

        Map<Long, String> fieldStates = new LinkedHashMap<>();
        long completedItems = 0;
        if (project.getTemplate() != null && project.getTemplate().getFields() != null) {
            for (FormField field : project.getTemplate().getFields()) {
                List<UploadedFile> entries = filesByField.getOrDefault(field.getId(), List.of());
                String state = itemState(project.isAiEnabled(), entries);
                fieldStates.put(field.getId(), state);
                if (!"AWAITING".equals(state)) {
                    completedItems++;
                }
            }
        }

        long totalItems = fieldStates.size();
        int percent = totalItems == 0 ? 0 : (int) Math.round((completedItems * 100.0) / totalItems);

        boolean downloadable = files.stream().anyMatch(file ->
            (file.getFilePath() != null && !file.getFilePath().isBlank()
                && storageService.exists(file.getFilePath()))
            || (file.getTextValue() != null && !file.getTextValue().isBlank()));

        String shortUrl = shortUrl(project);

        model.addAttribute("project", project);
        model.addAttribute("files", files);
        model.addAttribute("filesByField", filesByField);
        model.addAttribute("fieldStates", fieldStates);
        model.addAttribute("completedItems", completedItems);
        model.addAttribute("totalItems", totalItems);
        model.addAttribute("progressPercent", percent);
        model.addAttribute("downloadable", downloadable);
        model.addAttribute("shortUrl", shortUrl);
        model.addAttribute("pendingAiCount", files.stream()
            .filter(f -> "PENDING".equals(f.getAiStatus())).count());

        model.addAttribute("aiConversionQuotaUsed", conversionQuotaService.getUsedThisMonth(user.getId()));
        model.addAttribute("aiConversionQuotaLimit", conversionQuotaService.getMonthlyLimit(user));

        Map<Long, List<FileConversionJob>> conversionsByFile = new LinkedHashMap<>();
        List<FileConversionJob> allProjectConversions =
            fileConversionJobRepository.findByProjectIdOrderByCreatedAtDesc(project.getId());
        for (FileConversionJob job : allProjectConversions) {
            if (!"DONE".equals(job.getStatus())
                    || job.getUploadedFile() == null
                    || job.getUploadedFile().getId() == null) {
                continue;
            }
            List<FileConversionJob> completed = conversionsByFile.computeIfAbsent(
                job.getUploadedFile().getId(), key -> new java.util.ArrayList<>());
            if (completed.size() < 3) {
                completed.add(job);
            }
        }
        model.addAttribute("conversionsByFile", conversionsByFile);
        List<FileConversionJob> projectConversions = allProjectConversions.size() > 20
            ? new java.util.ArrayList<>(allProjectConversions.subList(0, 20))
            : allProjectConversions;
        model.addAttribute("projectConversions", projectConversions);
        Map<Long, List<ConversionWarning>> conversionWarningsById = new LinkedHashMap<>();
        for (FileConversionJob job : projectConversions) {
            conversionWarningsById.put(job.getId(), parseConversionWarnings(job.getWarningsJson()));
        }
        model.addAttribute("conversionWarningsById", conversionWarningsById);

        model.addAttribute("agentLogs", agentLogRepository.findByProjectIdOrderByCreatedAtDesc(project.getId()));
        model.addAttribute("user", user);
        return "project-detail";
    }

    private List<ConversionWarning> parseConversionWarnings(String json) {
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

    /** Absolute {@code /p/{slug}} URL for the share popover and the preview button. */
    private String shortUrl(Project project) {
        if (project.getSlug() == null || project.getSlug().isBlank()) {
            return null;
        }
        return ServletUriComponentsBuilder.fromCurrentContextPath()
            .path("/p/")
            .path(project.getSlug())
            .toUriString();
    }

    /**
     * Shares its vocabulary with the client portal ({@code APPROVED},
     * {@code NEEDS_FIX}, {@code CHECKING}, {@code PROVIDED}, {@code ERROR},
     * {@code AWAITING}) so the badge wording stays consistent everywhere.
     */
    private String itemState(boolean aiEnabled, List<UploadedFile> entries) {
        List<UploadedFile> content = entries.stream()
            .filter(this::hasContent)
            .toList();
        if (content.isEmpty()) {
            return "AWAITING";
        }
        if (content.stream().anyMatch(f -> "NEEDS_FIX".equals(f.getAiStatus()))) {
            return "NEEDS_FIX";
        }
        if (content.stream().anyMatch(f -> "ERROR".equals(f.getAiStatus()))) {
            return "ERROR";
        }
        if (!aiEnabled) {
            return "PROVIDED";
        }
        boolean allApproved = content.stream().allMatch(f -> "APPROVED".equals(f.getAiStatus()));
        if (allApproved) {
            return "APPROVED";
        }
        boolean allDisabled = content.stream().allMatch(f -> "DISABLED".equals(f.getAiStatus()));
        if (allDisabled) {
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

    @GetMapping("/{id}/ai-status")
    @ResponseBody
    public Map<String, Long> aiStatus(@PathVariable Long id,
                                      @AuthenticationPrincipal UserDetails principal) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return Map.of("pendingCount",
            uploadedFileRepository.countByProjectIdAndAiStatus(project.getId(), "PENDING"));
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable Long id, @AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("project", project);
        model.addAttribute("user", user);
        return "project-edit";
    }

    @PostMapping("/{id}/edit")
    @Transactional
    public String update(@PathVariable Long id, @AuthenticationPrincipal UserDetails principal,
                         @RequestParam String name,
                         @RequestParam(required = false) String clientName,
                         @RequestParam(required = false) String clientEmail,
                         @RequestParam(required = false) String clientNote,
                         @RequestParam(defaultValue = "false") boolean autoChaseEmail,
                         @RequestParam(name = "aiEnabled", required = false) String[] aiEnabledParam,
                         RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        boolean aiEnabled = resolveBooleanFlag(aiEnabledParam, project.isAiEnabled());

        String validationError = validateProjectInput(name, clientName, clientEmail, null);
        if (validationError != null) {
            redirect.addFlashAttribute("error", validationError);
            return "redirect:/app/projects/" + id + "/edit";
        }

        project.setName(name);
        project.setClientName((clientName != null && !clientName.isBlank()) ? clientName.trim() : null);
        project.setClientEmail((clientEmail != null && !clientEmail.isBlank()) ? clientEmail.trim() : null);
        project.setClientNote((clientNote != null && !clientNote.isBlank()) ? clientNote.trim() : null);
        project.setAiEnabled(aiEnabled);
        project.setAutoChaseEmail(aiEnabled && autoChaseEmail);
        projectRepository.save(project);
        redirect.addFlashAttribute("success",
                messageSource.getMessage("proj.updated", null, LocaleContextHolder.getLocale()));
        return "redirect:/app/projects/" + id;
    }

    @PostMapping("/{projectId}/files/{fileId}/send-fix-email")
    public String sendFixEmail(@PathVariable Long projectId,
                               @PathVariable Long fileId,
                               @AuthenticationPrincipal UserDetails principal,
                               RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(projectId, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        UploadedFile file = uploadedFileRepository.findById(fileId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (file.getProject() == null || !projectId.equals(file.getProject().getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        if (project.getClientEmail() == null || project.getClientEmail().isBlank()) {
            redirect.addFlashAttribute("error", "No client email is set for this project. Add one before sending a fix email.");
            return "redirect:/app/projects/" + projectId;
        }

        verifierAgent.sendFixEmail(project, file, file.getAiFeedback(), false, AiLanguage.current());
        redirect.addFlashAttribute("success", "Fix email sent to " + project.getClientEmail() + ".");
        return "redirect:/app/projects/" + projectId;
    }

    @PostMapping("/{id}/chase")
    public String sendSmartReminder(@PathVariable Long id,
                                    @AuthenticationPrincipal UserDetails principal,
                                    RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (!project.isAiEnabled()) {
            redirect.addFlashAttribute("error",
                messageSource.getMessage("proj.reminder.aiDisabled", null, LocaleContextHolder.getLocale()));
            return "redirect:/app/projects/" + id;
        }

        if (project.getClientEmail() == null || project.getClientEmail().isBlank()) {
            redirect.addFlashAttribute("error",
                messageSource.getMessage("proj.reminder.noClientEmail", null, LocaleContextHolder.getLocale()));
            return "redirect:/app/projects/" + id;
        }

        List<UploadedFile> files = uploadedFileRepository.findByProjectId(project.getId());
        if (!hasOutstandingItems(project, files)) {
            redirect.addFlashAttribute("error",
                messageSource.getMessage("proj.reminder.nothingMissing", null, LocaleContextHolder.getLocale()));
            return "redirect:/app/projects/" + id;
        }

        agentQueueService.enqueueChaseClient(project, AiLanguage.current());
        redirect.addFlashAttribute("success",
            messageSource.getMessage("proj.reminder.queued", null, LocaleContextHolder.getLocale()));
        return "redirect:/app/projects/" + id;
    }

    /**
     * Mirrors ChaserAgent's selection: a required field without any submission is missing,
     * and any submitted file/answer flagged NEEDS_FIX requires correction.
     */
    private boolean hasOutstandingItems(Project project, List<UploadedFile> files) {
        if (project.getTemplate() == null || project.getTemplate().getFields() == null) {
            return false;
        }

        Map<Long, List<UploadedFile>> filesByField = new HashMap<>();
        for (UploadedFile file : files) {
            if (file.getFormField() != null && file.getFormField().getId() != null) {
                filesByField.computeIfAbsent(file.getFormField().getId(), key -> new java.util.ArrayList<>()).add(file);
            }
        }

        for (FormField field : project.getTemplate().getFields()) {
            List<UploadedFile> fieldFiles = filesByField.getOrDefault(field.getId(), List.of());
            if (fieldFiles.isEmpty()) {
                if (field.isRequired()) {
                    return true;
                }
                continue;
            }

            for (UploadedFile file : fieldFiles) {
                if ("NEEDS_FIX".equals(file.getAiStatus())) {
                    return true;
                }
            }
        }
        return false;
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id,
                         @AuthenticationPrincipal UserDetails principal,
                         RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();

        boolean deleted = projectDeletionService.deleteOwnedProject(id, user.getId());
        if (deleted) {
            redirect.addFlashAttribute("success",
                messageSource.getMessage("proj.deleted", null, LocaleContextHolder.getLocale()));
        } else {
            // Missing project or one owned by somebody else: never reveal or delete it.
            redirect.addFlashAttribute("error",
                messageSource.getMessage("proj.deleteNotFound", null, LocaleContextHolder.getLocale()));
        }
        return "redirect:/app/projects";
    }

    @PostMapping("/{id}/package-brief")
    public String generateBrief(@PathVariable Long id,
                                @AuthenticationPrincipal UserDetails principal,
                                RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (!project.isAiEnabled()) {
            redirect.addFlashAttribute("error", "AI is disabled for this project.");
            return "redirect:/app/projects/" + id;
        }

        briefPackagerAgent.packageProject(project, AiLanguage.current());
        redirect.addFlashAttribute("success", "AI Executive Brief generated.");
        return "redirect:/app/projects/" + id;
    }

    @PostMapping("/{projectId}/files/{fileId}/retry-ai")
    public String retryAi(@PathVariable Long projectId,
                          @PathVariable Long fileId,
                          @AuthenticationPrincipal UserDetails principal,
                          RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(projectId, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (!project.isAiEnabled()) {
            redirect.addFlashAttribute("error", "AI is disabled for this project.");
            return "redirect:/app/projects/" + projectId;
        }

        UploadedFile file = uploadedFileRepository.findById(fileId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (file.getProject() == null || !projectId.equals(file.getProject().getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        file.setAiStatus("PENDING");
        file.setAiFeedback(null);
        file.setVerifiedAt(null);
        uploadedFileRepository.save(file);

        agentQueueService.enqueueVerifyFile(project, file, AiLanguage.current());

        redirect.addFlashAttribute("success", "AI verification queued again.");
        return "redirect:/app/projects/" + projectId;
    }

    @GetMapping("/{projectId}/files/{fileId}")
    public ResponseEntity<Resource> downloadFile(@PathVariable Long projectId,
                                                 @PathVariable Long fileId,
                                                 @AuthenticationPrincipal UserDetails principal) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        projectRepository.findByIdAndUserId(projectId, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        UploadedFile file = uploadedFileRepository.findById(fileId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (file.getProject() == null || !projectId.equals(file.getProject().getId())
                || file.getFilePath() == null || file.getFilePath().isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        if (!storageService.exists(file.getFilePath())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        InputStream stream;
        try {
            stream = storageService.openStream(file.getFilePath());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        String filename = (file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank())
            ? file.getOriginalFilename()
            : file.getFilePath();
        String safeFilename = filename == null
            ? "download"
            : filename.replace("\"", "").replace("\r", "").replace("\n", "");

        Resource resource = new InputStreamResource(stream);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeFilename + "\"")
            .contentType(MediaType.APPLICATION_OCTET_STREAM);
        if (file.getFileSize() != null && file.getFileSize() > 0) {
            response.contentLength(file.getFileSize());
        }
        return response.body(resource);
    }

    /**
     * Streams every uploaded file for a project as a single ZIP archive. When
     * the client also answered text fields, a {@code responses.txt} summary is
     * added so the download is a complete brief. Only the project owner may
     * download it; anybody else gets a 404 that does not reveal the project.
     */
    @GetMapping("/{id}/download-all")
    public ResponseEntity<StreamingResponseBody> downloadAll(@PathVariable Long id,
                                                             @AuthenticationPrincipal UserDetails principal) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        List<UploadedFile> allFiles = uploadedFileRepository.findByProjectId(project.getId());
        List<UploadedFile> fileEntries = allFiles.stream()
            .filter(f -> f.getFilePath() != null && !f.getFilePath().isBlank())
            .filter(f -> storageService.exists(f.getFilePath()))
            .toList();
        List<UploadedFile> textEntries = allFiles.stream()
            .filter(f -> f.getTextValue() != null && !f.getTextValue().isBlank())
            .toList();

        if (fileEntries.isEmpty() && textEntries.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                "This project has no files or text answers to download yet.");
        }

        long totalBytes = fileEntries.stream()
            .mapToLong(f -> f.getFileSize() == null ? 0L : Math.max(0L, f.getFileSize()))
            .sum();
        if (totalBytes > MAX_ZIP_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                "This project is too large to download as a single ZIP archive.");
        }

        String slug = (project.getSlug() != null && !project.getSlug().isBlank())
            ? project.getSlug()
            : "project-" + project.getId();
        String responsesText = textEntries.isEmpty() ? null : buildResponsesText(project, textEntries);

        StreamingResponseBody body = outputStream -> {
            Set<String> usedNames = new HashSet<>();
            long written = 0L;
            try (ZipOutputStream zip = new ZipOutputStream(outputStream)) {
                for (UploadedFile file : fileEntries) {
                    String rawName = (file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank())
                        ? file.getOriginalFilename()
                        : "file-" + file.getId();
                    String entryName = uniqueZipEntryName(sanitizeZipEntryName(rawName), usedNames);
                    try (InputStream in = storageService.openStream(file.getFilePath())) {
                        zip.putNextEntry(new ZipEntry(entryName));
                        byte[] buffer = new byte[8192];
                        int read;
                        while ((read = in.read(buffer)) != -1) {
                            written += read;
                            if (written > MAX_ZIP_BYTES) {
                                throw new IOException("ZIP archive exceeds the 250 MB limit.");
                            }
                            zip.write(buffer, 0, read);
                        }
                        zip.closeEntry();
                    } catch (IOException e) {
                        // A missing blob should not abort the whole archive.
                        if (written > MAX_ZIP_BYTES) {
                            throw e;
                        }
                    }
                }

                if (responsesText != null) {
                    byte[] textBytes = responsesText.getBytes(StandardCharsets.UTF_8);
                    written += textBytes.length;
                    if (written > MAX_ZIP_BYTES) {
                        throw new IOException("ZIP archive exceeds the 250 MB limit.");
                    }
                    zip.putNextEntry(new ZipEntry(uniqueZipEntryName("responses.txt", usedNames)));
                    zip.write(textBytes);
                    zip.closeEntry();
                }
            }
        };

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + slug + "-files.zip\"")
            .contentType(MediaType.parseMediaType("application/zip"))
            .body(body);
    }

    /**
     * Stores auto-reminder settings for a project and returns the values the
     * share popover needs to render itself. A blank {@code dueDate} clears the
     * existing date; an invalid ISO date is rejected with 400.
     */
    @PostMapping("/{id}/share-settings")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> updateShareSettings(
            @PathVariable Long id,
            @RequestParam(required = false) Boolean autoReminderEnabled,
            @RequestParam(required = false) String dueDate,
            @AuthenticationPrincipal UserDetails principal) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (dueDate != null) {
            if (dueDate.isBlank()) {
                project.setDueDate(null);
            } else {
                try {
                    project.setDueDate(LocalDate.parse(dueDate.trim()));
                } catch (DateTimeParseException e) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Invalid due date. Use the ISO format YYYY-MM-DD.");
                }
            }
        }
        if (autoReminderEnabled != null) {
            project.setAutoReminderEnabled(autoReminderEnabled);
        }
        projectSlugService.assignSlugIfMissing(project);
        projectRepository.save(project);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("slug", project.getSlug());
        body.put("shortUrl", "/p/" + project.getSlug());
        body.put("dueDate", project.getDueDate() != null ? project.getDueDate().toString() : null);
        body.put("autoReminderEnabled", project.isAutoReminderEnabled());
        return ResponseEntity.ok(body);
    }

    private String sanitizeZipEntryName(String rawName) {
        String name = rawName == null ? "" : rawName;
        name = name.replace("\r", "_").replace("\n", "_").replace("\u0000", "_");
        // Collapse every path separator / traversal fragment into an underscore.
        name = name.replace("\\", "/");
        while (name.contains("../")) {
            name = name.replace("../", "");
        }
        name = name.replace("/", "_").replace("\\", "_");
        name = name.trim();
        if (name.isEmpty() || name.equals(".") || name.equals("..")) {
            return "file";
        }
        return name;
    }

    private String uniqueZipEntryName(String baseName, Set<String> usedNames) {
        String candidate = baseName;
        int counter = 2;
        while (!usedNames.add(candidate.toLowerCase(Locale.ROOT))) {
            int dot = baseName.lastIndexOf('.');
            String stem = dot > 0 ? baseName.substring(0, dot) : baseName;
            String extension = dot > 0 ? baseName.substring(dot) : "";
            candidate = stem + "-" + counter + extension;
            counter++;
        }
        return candidate;
    }

    private String buildResponsesText(Project project, List<UploadedFile> textEntries) {
        StringBuilder builder = new StringBuilder();
        builder.append("Project: ").append(project.getName()).append('\n');
        if (project.getClientName() != null && !project.getClientName().isBlank()) {
            builder.append("Client: ").append(project.getClientName()).append('\n');
        }
        if (project.getDueDate() != null) {
            builder.append("Due date: ").append(project.getDueDate()).append('\n');
        }
        builder.append('\n');

        for (UploadedFile entry : textEntries) {
            String label = (entry.getFormField() != null && entry.getFormField().getLabel() != null)
                ? entry.getFormField().getLabel()
                : "Answer";
            builder.append(label).append(":\n")
                .append(entry.getTextValue()).append("\n\n");
        }
        return builder.toString();
    }
}
