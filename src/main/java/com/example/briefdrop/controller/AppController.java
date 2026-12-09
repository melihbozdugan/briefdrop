package com.example.briefdrop.controller;

import com.example.briefdrop.entity.*;
import com.example.briefdrop.repository.*;
import com.example.briefdrop.service.LimitService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

@Controller
public class AppController {

    private final ProjectRepository projectRepository;
    private final TemplateRepository templateRepository;
    private final UserRepository userRepository;
    private final UploadedFileRepository uploadedFileRepository;
    private final LimitService limitService;

    public AppController(ProjectRepository projectRepository, TemplateRepository templateRepository,
                         UserRepository userRepository, UploadedFileRepository uploadedFileRepository,
                         LimitService limitService) {
        this.projectRepository = projectRepository;
        this.templateRepository = templateRepository;
        this.userRepository = userRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.limitService = limitService;
    }

    @GetMapping("/app/dashboard")
    public String dashboard(@AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        List<Project> projects = projectRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        Plan plan = limitService.getUserPlan(user);

        long totalFiles = projects.stream()
            .mapToLong(p -> uploadedFileRepository.countByProjectId(p.getId()))
            .sum();

        long activeProjectCount = limitService.countActiveProjects(user);

        model.addAttribute("user", user);
        model.addAttribute("projects", projects);
        model.addAttribute("plan", plan);
        model.addAttribute("projectCount", activeProjectCount);
        model.addAttribute("pendingCount", projects.stream().filter(p -> "PENDING".equals(p.getStatus())).count());
        model.addAttribute("totalFiles", totalFiles);
        model.addAttribute("canCreate", limitService.canCreateProject(user));
        model.addAttribute("uploadedFileRepository", uploadedFileRepository);
        return "dashboard";
    }
}
