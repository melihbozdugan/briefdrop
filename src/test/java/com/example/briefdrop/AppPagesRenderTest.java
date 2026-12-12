package com.example.briefdrop;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Plan;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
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
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Renders the signed-in app pages through the real Thymeleaf engine with a
 * seeded project, so missing model attributes, broken fragments or expressions
 * that would surface as a blank screen fail the build instead of production.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "owner@briefdrop.test", roles = "USER")
class AppPagesRenderTest {

    private static final String OWNER_EMAIL = "owner@briefdrop.test";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TemplateRepository templateRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @MockitoBean
    private LimitService limitService;

    private Project project;

    @BeforeEach
    void seedData() {
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();

        User user = userRepository.save(new User(OWNER_EMAIL, "{noop}secret", "Owner Test"));

        Template template = new Template();
        template.setUser(user);
        template.setName("Brand Checklist");
        template.setDefault(false);
        template.setAdhoc(false);
        FormField field = new FormField();
        field.setTemplate(template);
        field.setLabel("Logo files");
        field.setFieldType("FILE");
        field.setRequired(true);
        field.setSortOrder(0);
        template.getFields().add(field);
        templateRepository.save(template);

        Project seeded = new Project();
        seeded.setUser(user);
        seeded.setTemplate(template);
        seeded.setName("Acme Rebrand");
        seeded.setClientName("Acme Inc.");
        seeded.setClientEmail("client@acme.test");
        seeded.setStatus("IN_PROGRESS");
        seeded.setAiEnabled(true);
        project = projectRepository.save(seeded);

        when(limitService.canCreateProject(any())).thenReturn(true);
        Plan freePlan = mock(Plan.class);
        when(freePlan.getName()).thenReturn("FREE");
        when(freePlan.getMaxProjects()).thenReturn(3);
        when(limitService.getUserPlan(any())).thenReturn(freePlan);
    }

    @Test
    void dashboardRenders() throws Exception {
        mockMvc.perform(get("/app/dashboard"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<body")))
                .andExpect(content().string(not(containsString("/app/billing"))))
                .andExpect(content().string(containsString("</body>")));
    }

    @Test
    void dashboardMobileLanguageSwitchSitsOutsideMenuPanel() throws Exception {
        String html = mockMvc.perform(get("/app/dashboard"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        int panelStart = html.indexOf("data-bd-mobile-panel");
        int headerEnd = html.lastIndexOf("</header>");
        assertTrue(panelStart > 0 && headerEnd > panelStart);

        String panel = html.substring(panelStart, headerEnd);
        assertFalse(panel.contains("aria-label=\"Language\""),
                "The language switch must not be duplicated inside the mobile menu panel");
        assertTrue(html.substring(0, panelStart).contains("data-bd-mobile-lang"),
                "The language switch must live in the mobile header bar");
    }

    @Test
    void projectsListRendersProjectTitle() throws Exception {
        mockMvc.perform(get("/app/projects"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<body")))
                .andExpect(content().string(containsString("Acme Rebrand")))
                .andExpect(content().string(not(containsString("/app/billing"))))
                .andExpect(content().string(containsString("</body>")));
    }

    @Test
    void billingRedirectsToDashboardWhenPricingIsHidden() throws Exception {
        mockMvc.perform(get("/app/billing"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/app/dashboard"));
    }

    @Test
    void projectDetailRendersProjectTitle() throws Exception {
        mockMvc.perform(get("/app/projects/" + project.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<body")))
                .andExpect(content().string(containsString("Acme Rebrand")))
                .andExpect(content().string(containsString("Logo files")))
                .andExpect(content().string(containsString("</body>")));
    }

    @Test
    void projectNewFormRenders() throws Exception {
        mockMvc.perform(get("/app/projects/new"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<body")))
                .andExpect(content().string(containsString("</body>")));
    }

    @Test
    void templatesListRenders() throws Exception {
        mockMvc.perform(get("/app/templates"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<body")))
                .andExpect(content().string(containsString("Brand Checklist")))
                .andExpect(content().string(containsString("</body>")));
    }
}
