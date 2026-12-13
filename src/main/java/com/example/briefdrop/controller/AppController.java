package com.example.briefdrop.controller;

import com.example.briefdrop.entity.*;
import com.example.briefdrop.repository.*;
import com.example.briefdrop.service.LimitService;
import com.example.briefdrop.service.ProjectOverviewService;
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
    private final ProjectOverviewService projectOverviewService;

    public AppController(ProjectRepository projectRepository, TemplateRepository templateRepository,
                         UserRepository userRepository, UploadedFileRepository uploadedFileRepository,
                         LimitService limitService, ProjectOverviewService projectOverviewService) {
        this.projectRepository = projectRepository;
        this.templateRepository = templateRepository;
        this.userRepository = userRepository;
        this.uploadedFileRepository = uploadedFileRepository;
        this.limitService = limitService;
        this.projectOverviewService = projectOverviewService;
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
        model.addAttribute("projectRows", projectOverviewService.buildRows(user.getId()));
        model.addAttribute("templates", templateRepository.findAccessibleNonAdhoc(user.getId()));
        model.addAttribute("plan", plan);
        model.addAttribute("projectCount", activeProjectCount);
        model.addAttribute("pendingCount", projects.stream().filter(p -> "PENDING".equals(p.getStatus())).count());
        model.addAttribute("totalFiles", totalFiles);
        model.addAttribute("canCreate", limitService.canCreateProject(user));
        model.addAttribute("uploadedFileRepository", uploadedFileRepository);
        return "dashboard";
    }

    /**
     * Lists the projects that have automatic reminders switched on, including
     * their due date and the last time a reminder went out. Scheduling details
     * will be added in a later phase.
     */
    @GetMapping("/app/reminders")
    public String reminders(@AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        List<Project> projects =
            projectRepository.findByUserIdAndAutoReminderEnabledTrueOrderByDueDateAsc(user.getId());
        model.addAttribute("user", user);
        model.addAttribute("projects", projects);
        return "reminders";
    }

    /** Account settings: email address and the interface language preference. */
    @GetMapping("/app/settings")
    public String settings(@AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        model.addAttribute("user", user);
        model.addAttribute("currentLanguage", org.springframework.context.i18n.LocaleContextHolder.getLocale().getLanguage());
        return "settings";
    }
}
