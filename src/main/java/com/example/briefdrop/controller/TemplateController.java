package com.example.briefdrop.controller;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

@Controller
@RequestMapping("/app/templates")
public class TemplateController {

    private final TemplateRepository templateRepository;
    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;

    public TemplateController(TemplateRepository templateRepository, UserRepository userRepository,
                              ProjectRepository projectRepository) {
        this.templateRepository = templateRepository;
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
    }

    @GetMapping
    public String list(@AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        List<Template> templates = templateRepository.findByUserIdOrUserIsNull(user.getId());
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
                         @RequestParam(required = false) String[] fieldFileTypes,
                         RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Template template = new Template();
        template.setUser(user);
        template.setName(name);

        if (fieldLabel != null) {
            for (int i = 0; i < fieldLabel.length; i++) {
                FormField field = new FormField();
                field.setTemplate(template);
                field.setLabel(fieldLabel[i]);
                field.setFieldType(fieldType != null && i < fieldType.length ? fieldType[i] : "TEXT");
                field.setDescription(fieldDesc != null && i < fieldDesc.length ? fieldDesc[i] : "");
                field.setPlaceholderText(fieldPlaceholder != null && i < fieldPlaceholder.length ? fieldPlaceholder[i] : "");
                field.setSortOrder(i);
                if (fieldFileTypes != null && i < fieldFileTypes.length) field.setAllowedFileTypes(fieldFileTypes[i]);
                if (fieldMaxCount != null && i < fieldMaxCount.length && !fieldMaxCount[i].isBlank()) field.setMaxCount(Integer.parseInt(fieldMaxCount[i]));
                if (fieldMaxSize != null && i < fieldMaxSize.length && !fieldMaxSize[i].isBlank()) field.setMaxFileSizeMb(Integer.parseInt(fieldMaxSize[i]));
                template.getFields().add(field);
            }
        }

        templateRepository.save(template);
        redirect.addFlashAttribute("success", "Template created successfully.");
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
                         @RequestParam(required = false) String[] fieldFileTypes,
                         RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Template template = templateRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN));

        if (projectRepository.existsByTemplateId(id)) {
            redirect.addFlashAttribute("error", "This template is used by existing projects and cannot be edited.");
            return "redirect:/app/templates/" + id;
        }

        template.setName(name);
        template.getFields().clear();

        if (fieldLabel != null) {
            for (int i = 0; i < fieldLabel.length; i++) {
                FormField field = new FormField();
                field.setTemplate(template);
                field.setLabel(fieldLabel[i]);
                field.setFieldType(fieldType != null && i < fieldType.length ? fieldType[i] : "TEXT");
                field.setDescription(fieldDesc != null && i < fieldDesc.length ? fieldDesc[i] : "");
                field.setPlaceholderText(fieldPlaceholder != null && i < fieldPlaceholder.length ? fieldPlaceholder[i] : "");
                field.setSortOrder(i);
                if (fieldFileTypes != null && i < fieldFileTypes.length) field.setAllowedFileTypes(fieldFileTypes[i]);
                if (fieldMaxCount != null && i < fieldMaxCount.length && !fieldMaxCount[i].isBlank()) field.setMaxCount(Integer.parseInt(fieldMaxCount[i]));
                if (fieldMaxSize != null && i < fieldMaxSize.length && !fieldMaxSize[i].isBlank()) field.setMaxFileSizeMb(Integer.parseInt(fieldMaxSize[i]));
                template.getFields().add(field);
            }
        }

        templateRepository.save(template);
        redirect.addFlashAttribute("success", "Template updated successfully.");
        return "redirect:/app/templates/" + id;
    }
}
