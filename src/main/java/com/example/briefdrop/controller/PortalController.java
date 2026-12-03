package com.example.briefdrop.controller;

import com.example.briefdrop.entity.*;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;

@Controller
@RequestMapping("/portal")
public class PortalController {

    private final ProjectRepository projectRepository;
    private final UploadedFileRepository uploadedFileRepository;

    @Value("${briefdrop.upload.dir:uploads}")
    private String uploadDir;

    public PortalController(ProjectRepository projectRepository, UploadedFileRepository uploadedFileRepository) {
        this.projectRepository = projectRepository;
        this.uploadedFileRepository = uploadedFileRepository;
    }

    @PostConstruct
    public void init() throws IOException {
        Files.createDirectories(Paths.get(uploadDir));
    }

    @GetMapping("/{token}")
    public String portal(@PathVariable String token, Model model) {
        return projectRepository.findByMagicToken(token)
            .map(project -> {
                model.addAttribute("project", project);
                model.addAttribute("agency", project.getUser());
                model.addAttribute("fields", project.getTemplate().getFields());
                model.addAttribute("existing", uploadedFileRepository.findByProjectId(project.getId()));
                return "portal";
            })
            .orElse("portal-invalid");
    }

    @PostMapping("/{token}")
    public String upload(@PathVariable String token,
                         @RequestParam(required = false) List<Long> fieldId,
                         @RequestParam(required = false) List<String> textValue,
                         @RequestParam(required = false) List<MultipartFile> file) throws IOException {
        Project project = projectRepository.findByMagicToken(token)
            .orElseThrow(() -> new IllegalArgumentException("Invalid link."));

        List<FormField> fields = project.getTemplate().getFields();

        for (int i = 0; i < fields.size(); i++) {
            FormField field = fields.get(i);
            String text = (textValue != null && i < textValue.size()) ? textValue.get(i) : null;
            MultipartFile uploaded = (file != null && i < file.size()) ? file.get(i) : null;

            if ("FILE".equals(field.getFieldType()) && uploaded != null && !uploaded.isEmpty()) {
                String filename = UUID.randomUUID() + "_" + uploaded.getOriginalFilename();
                Path dest = Paths.get(uploadDir, filename);
                Files.copy(uploaded.getInputStream(), dest);

                UploadedFile uf = uploadedFileRepository
                    .findByProjectIdAndFormFieldId(project.getId(), field.getId())
                    .orElse(new UploadedFile());
                uf.setProject(project);
                uf.setFormField(field);
                uf.setFilePath(dest.toString());
                uf.setOriginalFilename(uploaded.getOriginalFilename());
                uf.setFileSize(uploaded.getSize());
                uf.setTextValue(null);
                uploadedFileRepository.save(uf);
            } else if ("TEXT".equals(field.getFieldType()) || "PASSWORD".equals(field.getFieldType())) {
                if (text != null && !text.isBlank()) {
                    UploadedFile uf = uploadedFileRepository
                        .findByProjectIdAndFormFieldId(project.getId(), field.getId())
                        .orElse(new UploadedFile());
                    uf.setProject(project);
                    uf.setFormField(field);
                    uf.setFilePath(null);
                    uf.setOriginalFilename(null);
                    uf.setFileSize(null);
                    uf.setTextValue(text);
                    uploadedFileRepository.save(uf);
                }
            }
        }

        long uploadedCount = uploadedFileRepository.countByProjectId(project.getId());
        long requiredCount = fields.stream().filter(FormField::isRequired).count();
        if (uploadedCount >= requiredCount) {
            project.setStatus("COMPLETED");
        } else {
            project.setStatus("IN_PROGRESS");
        }
        projectRepository.save(project);

        return "redirect:/portal/" + token + "?success";
    }
}
