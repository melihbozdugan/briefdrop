package com.example.briefdrop.controller;

import com.example.briefdrop.entity.Plan;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.*;
import com.example.briefdrop.service.AgentQueueService;
import com.example.briefdrop.service.BriefPackagerAgent;
import com.example.briefdrop.service.ChaserAgent;
import com.example.briefdrop.service.LimitService;
import com.example.briefdrop.service.ReminderService;
import com.example.briefdrop.service.StorageService;
import com.example.briefdrop.service.VerifierAgent;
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
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.io.IOException;
import java.util.List;

@Controller
@RequestMapping("/app/projects")
public class ProjectController {

    private final ProjectRepository projectRepository;
    private final TemplateRepository templateRepository;
    private final UserRepository userRepository;
    private final LimitService limitService;
    private final ReminderService reminderService;
    private final UploadedFileRepository uploadedFileRepository;
    private final StorageService storageService;
    private final AgentLogRepository agentLogRepository;
    private final VerifierAgent verifierAgent;
    private final ChaserAgent chaserAgent;
    private final BriefPackagerAgent briefPackagerAgent;
    private final AgentQueueService agentQueueService;

    public ProjectController(ProjectRepository projectRepository, TemplateRepository templateRepository,
                             UserRepository userRepository, LimitService limitService, ReminderService reminderService,
                             UploadedFileRepository uploadedFileRepository, StorageService storageService,
                             AgentLogRepository agentLogRepository, VerifierAgent verifierAgent,
                             ChaserAgent chaserAgent, BriefPackagerAgent briefPackagerAgent,
                             AgentQueueService agentQueueService) {
        this.projectRepository = projectRepository;
        this.templateRepository = templateRepository;
        this.userRepository = userRepository;
        this.limitService = limitService;
        this.reminderService = reminderService;
        this.uploadedFileRepository = uploadedFileRepository;
        this.storageService = storageService;
        this.agentLogRepository = agentLogRepository;
        this.verifierAgent = verifierAgent;
        this.chaserAgent = chaserAgent;
        this.briefPackagerAgent = briefPackagerAgent;
        this.agentQueueService = agentQueueService;
    }

    @GetMapping
    public String list(@AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        List<Project> projects = projectRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        model.addAttribute("projects", projects);
        model.addAttribute("user", user);
        model.addAttribute("canCreateProject", limitService.canCreateProject(user));
        return "projects";
    }

    @GetMapping("/new")
    public String createForm(@AuthenticationPrincipal UserDetails principal, Model model,
                             RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        if (!limitService.canCreateProject(user)) {
            redirect.addFlashAttribute("error", "Project limit reached. Please upgrade your plan to create more projects.");
            return "redirect:/app/projects";
        }
        List<Template> templates = templateRepository.findByUserIdOrUserIsNull(user.getId());
        model.addAttribute("templates", templates);
        model.addAttribute("user", user);
        return "project-form";
    }

    @PostMapping("/new")
    public String create(@AuthenticationPrincipal UserDetails principal,
                         @RequestParam String name,
                         @RequestParam Long templateId,
                         @RequestParam(required = false) String clientName,
                         @RequestParam(required = false) String clientEmail,
                         @RequestParam(defaultValue = "false") boolean autoChaseEmail,
                         RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();

        if (!limitService.canCreateProject(user)) {
            redirect.addFlashAttribute("error", "Project limit reached. Please upgrade your plan to create more projects.");
            return "redirect:/app/projects";
        }

        Template template = templateRepository.findAccessibleById(templateId, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        Plan plan = limitService.getUserPlan(user);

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
        project.setAutoChaseEmail(autoChaseEmail);
        projectRepository.save(project);

        if (plan.isHasReminders()) {
            reminderService.createReminder(project, 48);
        }

        redirect.addFlashAttribute("success", "Project created! Share the magic link with your client.");
        return "redirect:/app/projects";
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

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, @AuthenticationPrincipal UserDetails principal, Model model) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        List<UploadedFile> files = uploadedFileRepository.findByProjectId(project.getId());
        model.addAttribute("project", project);
        model.addAttribute("files", files);
        model.addAttribute("agentLogs", agentLogRepository.findByProjectIdOrderByCreatedAtDesc(project.getId()));
        model.addAttribute("user", user);
        return "project-detail";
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
    public String update(@PathVariable Long id, @AuthenticationPrincipal UserDetails principal,
                         @RequestParam String name,
                         @RequestParam(required = false) String clientName,
                         @RequestParam(required = false) String clientEmail,
                         @RequestParam(defaultValue = "false") boolean autoChaseEmail,
                         RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        project.setName(name);
        project.setClientName((clientName != null && !clientName.isBlank()) ? clientName.trim() : null);
        project.setClientEmail((clientEmail != null && !clientEmail.isBlank()) ? clientEmail.trim() : null);
        project.setAutoChaseEmail(autoChaseEmail);
        projectRepository.save(project);
        redirect.addFlashAttribute("success", "Project updated.");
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

        verifierAgent.sendFixEmail(project, file, file.getAiFeedback(), false);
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

        boolean sent = chaserAgent.chaseProject(project, false);
        if (sent) {
            redirect.addFlashAttribute("success", "Smart reminder sent to client.");
        } else {
            redirect.addFlashAttribute("error",
                "No reminder sent — ensure client email is set and there are missing or needs-fix items.");
        }
        return "redirect:/app/projects/" + id;
    }

    @PostMapping("/{id}/package-brief")
    public String generateBrief(@PathVariable Long id,
                                @AuthenticationPrincipal UserDetails principal,
                                RedirectAttributes redirect) {
        User user = userRepository.findByEmail(principal.getUsername()).orElseThrow();
        Project project = projectRepository.findByIdAndUserId(id, user.getId())
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        briefPackagerAgent.packageProject(project);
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

        UploadedFile file = uploadedFileRepository.findById(fileId)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));

        if (file.getProject() == null || !projectId.equals(file.getProject().getId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        file.setAiStatus("PENDING");
        file.setAiFeedback(null);
        file.setVerifiedAt(null);
        uploadedFileRepository.save(file);

        agentQueueService.enqueueVerifyFile(project, file);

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

        Resource resource;
        try {
            resource = storageService.loadAsResource(file.getFilePath());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }

        String filename = (file.getOriginalFilename() != null && !file.getOriginalFilename().isBlank())
            ? file.getOriginalFilename()
            : file.getFilePath();
        String safeFilename = filename == null
            ? "download"
            : filename.replace("\"", "").replace("\r", "").replace("\n", "");

        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + safeFilename + "\"")
            .contentType(MediaType.APPLICATION_OCTET_STREAM)
            .body(resource);
    }
}
