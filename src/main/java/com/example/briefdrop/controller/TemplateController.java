package com.example.briefdrop.controller;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Locale;
import java.util.Set;

@Controller
@RequestMapping("/app/templates")
public class TemplateController {

    private static final Set<String> VALID_FIELD_TYPES = Set.of(
        "TEXT", "LONG_TEXT", "FILE", "PASSWORD", "URL", "NUMBER", "EMAIL");
    private static final int MIN_FILE_SIZE_MB = 1;
    private static final int MAX_FILE_SIZE_MB = 500;
    private static final int MIN_MAX_COUNT = 1;
    private static final int MAX_MAX_COUNT = 100;

    private final TemplateRepository templateRepository;
    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final MessageSource messageSource;

    public TemplateController(TemplateRepository templateRepository, UserRepository userRepository,
                              ProjectRepository projectRepository, MessageSource messageSource) {
        this.templateRepository = templateRepository;
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
        this.messageSource = messageSource;
    }

    @GetMapping
    public String list(@AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        List<Template> templates = templateRepository.findAccessibleNonAdhoc(user.getId());
        model.addAttribute("templates", templates);
        model.addAttribute("user", user);
        return "templates";
    }

    @GetMapping("/new")
    public String createForm(Model model) {
        model.addAttribute("template", new Template());
        return "template-form";
    }

    @PostMapping("/new")
    public String create(@AuthenticationPrincipal UserDetails principal,
                         @RequestParam String name,
                         @RequestParam(required = false) String[] fieldLabel,
                         @RequestParam(required = false) String[] fieldType,
                         @RequestParam(required = false) String[] fieldDesc,
                         @RequestParam(required = false) String[] fieldPlaceholder,
                         @RequestParam(required = false) String[] fieldMaxCount,
                         @RequestParam(required = false) String[] fieldMaxSize,
                         HttpServletRequest request,
                         RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        String[] fieldFileTypes = request.getParameterValues("fieldFileTypes");
        Template template = new Template();
        template.setUser(user);
        template.setName(name);

        if (fieldLabel != null) {
            for (int i = 0; i < fieldLabel.length; i++) {
                FormField field = new FormField();
                field.setTemplate(template);
                field.setLabel(fieldLabel[i]);
                field.setFieldType(normalizeFieldType(fieldType, i));
                field.setDescription(fieldDesc != null && i < fieldDesc.length ? fieldDesc[i] : "");
                field.setPlaceholderText(fieldPlaceholder != null && i < fieldPlaceholder.length ? fieldPlaceholder[i] : "");
                field.setSortOrder(i);
                if (fieldFileTypes != null && i < fieldFileTypes.length) field.setAllowedFileTypes(fieldFileTypes[i]);
                field.setMaxCount(parseBoundedInt(fieldMaxCount, i, MIN_MAX_COUNT, MAX_MAX_COUNT, 1));
                field.setMaxFileSizeMb(parseBoundedInt(fieldMaxSize, i, MIN_FILE_SIZE_MB, MAX_FILE_SIZE_MB, 10));
                template.getFields().add(field);
            }
        }

        templateRepository.save(template);
        redirect.addFlashAttribute("success",
                messageSource.getMessage("tpl.created", null, LocaleContextHolder.getLocale()));
        return "redirect:/app/templates";
    }

    @GetMapping("/{id}")
    public String view(@PathVariable Long id, @AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Template template = templateRepository.findAccessibleById(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        model.addAttribute("template", template);
        model.addAttribute("user", user);
        return "template-view";
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable Long id, @AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Template template = templateRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));
        model.addAttribute("template", template);
        model.addAttribute("user", user);
        return "template-edit";
    }

    @PostMapping("/{id}/edit")
    public String update(@PathVariable Long id, @AuthenticationPrincipal UserDetails principal,
                         @RequestParam String name,
                         @RequestParam(required = false) String[] fieldLabel,
                         @RequestParam(required = false) String[] fieldType,
                         @RequestParam(required = false) String[] fieldDesc,
                         @RequestParam(required = false) String[] fieldPlaceholder,
                         @RequestParam(required = false) String[] fieldMaxCount,
                         @RequestParam(required = false) String[] fieldMaxSize,
                         HttpServletRequest request,
                         RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        String[] fieldFileTypes = request.getParameterValues("fieldFileTypes");
        Template template = templateRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));

        if (projectRepository.existsByTemplateId(id)) {
            redirect.addFlashAttribute("error",
                    messageSource.getMessage("tpl.inUseError", null, LocaleContextHolder.getLocale()));
            return "redirect:/app/templates/" + id;
        }

        template.setName(name);
        template.getFields().clear();

        if (fieldLabel != null) {
            for (int i = 0; i < fieldLabel.length; i++) {
                FormField field = new FormField();
                field.setTemplate(template);
                field.setLabel(fieldLabel[i]);
                field.setFieldType(normalizeFieldType(fieldType, i));
                field.setDescription(fieldDesc != null && i < fieldDesc.length ? fieldDesc[i] : "");
                field.setPlaceholderText(fieldPlaceholder != null && i < fieldPlaceholder.length ? fieldPlaceholder[i] : "");
                field.setSortOrder(i);
                if (fieldFileTypes != null && i < fieldFileTypes.length) field.setAllowedFileTypes(fieldFileTypes[i]);
                field.setMaxCount(parseBoundedInt(fieldMaxCount, i, MIN_MAX_COUNT, MAX_MAX_COUNT, 1));
                field.setMaxFileSizeMb(parseBoundedInt(fieldMaxSize, i, MIN_FILE_SIZE_MB, MAX_FILE_SIZE_MB, 10));
                template.getFields().add(field);
            }
        }

        templateRepository.save(template);
        redirect.addFlashAttribute("success",
                messageSource.getMessage("tpl.updated", null, LocaleContextHolder.getLocale()));
        return "redirect:/app/templates/" + id;
    }

    private String normalizeFieldType(String[] fieldTypes, int index) {
        String candidate = fieldTypes != null && index < fieldTypes.length ? fieldTypes[index] : null;
        if (candidate == null) {
            return "TEXT";
        }
        String normalized = candidate.trim().toUpperCase(Locale.ROOT);
        return VALID_FIELD_TYPES.contains(normalized) ? normalized : "TEXT";
    }

    private int parseBoundedInt(String[] values, int index, int min, int max, int fallback) {
        if (values == null || index >= values.length || values[index] == null || values[index].isBlank()) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(values[index].trim());
            return Math.max(min, Math.min(max, parsed));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
