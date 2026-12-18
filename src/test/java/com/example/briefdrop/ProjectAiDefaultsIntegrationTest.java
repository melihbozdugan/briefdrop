package com.example.briefdrop;

import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.FileConversionJobRepository;
import com.example.briefdrop.repository.NotificationRepository;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.LimitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = ProjectAiDefaultsIntegrationTest.OWNER_EMAIL, roles = "USER")
class ProjectAiDefaultsIntegrationTest {

    static final String OWNER_EMAIL = "ai-defaults-owner@briefdrop.test";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private TemplateRepository templateRepository;
    @Autowired
    private ProjectRepository projectRepository;
    @Autowired
    private UploadedFileRepository uploadedFileRepository;
    @Autowired
    private FileConversionJobRepository jobRepository;
    @Autowired
    private NotificationRepository notificationRepository;

    @MockitoBean
    private LimitService limitService;

    private User owner;

    @BeforeEach
    void seedData() {
        notificationRepository.deleteAll();
        jobRepository.deleteAll();
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();
        owner = userRepository.save(new User(OWNER_EMAIL, "{noop}secret", "AI Defaults Owner"));
        when(limitService.canCreateProject(any())).thenReturn(true);
    }

    private Project latestProject() {
        return projectRepository.findByUserIdOrderByCreatedAtDesc(owner.getId()).stream()
            .findFirst().orElseThrow();
    }

    @Test
    void createWithoutAiEnabledParamDefaultsToTrueAndDetailRendersConversionsPanel() throws Exception {
        mockMvc.perform(post("/app/projects/create")
                .with(csrf())
                .param("name", "Default AI Project")
                .param("templateId", "BLANK")
                .param("clientEmail", ""))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrlPattern("/app/projects/*/fields?setup=true"));

        Project project = latestProject();
        assertTrue(project.isAiEnabled(), "New projects must default to AI enabled");

        mockMvc.perform(get("/app/projects/" + project.getId()))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("id=\"conversions\"")))
            .andExpect(content().string(containsString("data-bd-conversions-root")))
            .andExpect(content().string(containsString("data-bd-conversions-empty")));
    }

    @Test
    void createWithExplicitFalseDisablesAi() throws Exception {
        mockMvc.perform(post("/app/projects/create")
                .with(csrf())
                .param("name", "Opt Out Project")
                .param("templateId", "BLANK")
                .param("aiEnabled", "false"))
            .andExpect(status().is3xxRedirection());

        Project project = latestProject();
        assertFalse(project.isAiEnabled(), "Explicit aiEnabled=false must be honored");
    }

    @Test
    void createWithHiddenFallbackAndCheckedBoxResolvesToTrue() throws Exception {
        mockMvc.perform(post("/app/projects/create")
                .with(csrf())
                .param("name", "Fallback Project")
                .param("templateId", "BLANK")
                .param("aiEnabled", "false")
                .param("aiEnabled", "true"))
            .andExpect(status().is3xxRedirection());

        assertTrue(latestProject().isAiEnabled());
    }

    @Test
    void newProjectFormCarriesAiEnabledTrueIntoCustomize() throws Exception {
        mockMvc.perform(post("/app/projects/new")
                .with(csrf())
                .param("name", "Customize Project")
                .param("templateId", "CUSTOM"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("name=\"aiEnabled\"")))
            .andExpect(content().string(containsString("value=\"true\"")));
    }
}
