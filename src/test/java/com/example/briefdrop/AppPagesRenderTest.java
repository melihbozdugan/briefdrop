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

import java.time.LocalDate;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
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

        int panelStart = html.indexOf("id=\"bd-app-mobile-menu\"");
        int mainStart = html.indexOf("<main", panelStart);
        assertTrue(panelStart > 0 && mainStart > panelStart);

        String panel = html.substring(panelStart, mainStart);
        assertFalse(panel.contains("aria-label=\"Language\""),
                "The language switch must not be duplicated inside the mobile menu panel");
        assertFalse(panel.contains("data-bd-mobile-lang"),
                "The mobile menu panel must not contain a second language switch");
        assertTrue(html.substring(0, panelStart).contains("data-bd-mobile-lang"),
                "The language switch must live in the mobile top bar");
    }

    @Test
    void dashboardUsesDesktopSidebarShell() throws Exception {
        String html = mockMvc.perform(get("/app/dashboard"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("hidden md:flex md:flex-col md:fixed"),
                "Desktop sidebar shell must be rendered");
        assertTrue(html.contains("md:w-60"), "Sidebar must keep a fixed 240px width");
        assertTrue(html.contains("/app/reminders"), "Sidebar must link to reminders");
        assertTrue(html.contains("/app/settings"), "Sidebar must link to settings");
    }

    @Test
    void remindersPageRendersEmptyState() throws Exception {
        mockMvc.perform(get("/app/reminders"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<body")))
                .andExpect(content().string(containsString("No automatic reminders yet")))
                .andExpect(content().string(containsString("</body>")));
    }

    @Test
    void remindersPageRendersActiveRowWithToggleAndShareSettings() throws Exception {
        project.setAutoReminderEnabled(true);
        project.setClientEmail("client@acme.test");
        projectRepository.save(project);

        mockMvc.perform(get("/app/reminders"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Acme Rebrand")))
                .andExpect(content().string(containsString("data-bd-reminder-row")))
                .andExpect(content().string(containsString("data-bd-reminder-toggle")))
                .andExpect(content().string(containsString("data-bd-reminder-badge")))
                .andExpect(content().string(containsString("data-bd-progress")))
                .andExpect(content().string(containsString("0/1 items")))
                .andExpect(content().string(containsString("client@acme.test")))
                .andExpect(content().string(containsString(
                        "/app/projects/" + project.getId() + "/share-settings")))
                .andExpect(content().string(containsString("Open project")))
                .andExpect(content().string(containsString("data-bd-reminder-summary")))
                .andExpect(content().string(not(containsString("/app/billing"))));
    }

    @Test
    void settingsLanguageCardHasSingleCleanChoiceGroup() throws Exception {
        String html = mockMvc.perform(get("/app/settings"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        int cardStart = html.indexOf("id=\"bd-language-card\"");
        assertTrue(cardStart > 0, "The language card must be rendered");
        int cardEnd = html.indexOf("</section>", cardStart);
        assertTrue(cardEnd > cardStart);

        String card = html.substring(cardStart, cardEnd);

        assertFalse(card.contains("aria-label=\"Language\""),
                "The duplicated EN | TR pill must be gone from the language card");
        assertFalse(card.contains("data-bd-mobile-lang"),
                "The language card must not reuse the header pill");
        assertFalse(card.contains("bd-btn-secondary"),
                "The old duplicate button row must be replaced by the option cards");

        assertTrue(card.contains("data-bd-lang-option=\"en\""), "English option missing");
        assertTrue(card.contains("data-bd-lang-option=\"tr\""), "Turkish option missing");
        assertTrue(card.contains(">English<"), "English label missing");
        assertTrue(card.contains(">Türkçe<"), "Turkish label missing");
        assertTrue(card.contains("border-emerald-600"), "The active language needs an emerald border");
        assertTrue(card.contains("bg-emerald-50"), "The active language needs an emerald tint");
        assertTrue(card.contains("text-emerald-800"), "The active language needs emerald text");
        assertTrue(card.contains("M5 13l4 4L19 7"), "The active language needs a check mark");
        assertTrue(card.contains("border-slate-200"), "The inactive language needs a quiet slate border");
    }

    @Test
    void settingsPageRendersAccountEmail() throws Exception {
        mockMvc.perform(get("/app/settings"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("<body")))
                .andExpect(content().string(containsString(OWNER_EMAIL)))
                .andExpect(content().string(containsString("</body>")));
    }

    @Test
    void appPagesRenderFoucFreeThemeInitAndToggle() throws Exception {
        for (String path : new String[]{"/app/dashboard", "/app/projects", "/app/settings"}) {
            String html = mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            assertTrue(html.contains("localStorage.getItem('bd_theme')"),
                    path + " must read the saved theme before first paint");
            assertTrue(html.contains("prefers-color-scheme: dark"),
                    path + " must follow the OS theme in system mode");
            assertTrue(html.contains("classList.toggle('dark'"),
                    path + " must toggle html.dark from the head script");
            assertTrue(html.contains("html.dark"),
                    path + " must ship the central dark stylesheet");
            assertTrue(html.contains("data-bd-theme-toggle"),
                    path + " must render the theme toggle");
        }
    }

    @Test
    void settingsRendersAppearanceOptions() throws Exception {
        String html = mockMvc.perform(get("/app/settings"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        int cardStart = html.indexOf("id=\"bd-appearance-card\"");
        assertTrue(cardStart > 0, "The appearance card must be rendered");

        int languageStart = html.indexOf("id=\"bd-language-card\"");
        assertTrue(languageStart > 0 && cardStart > languageStart,
                "The appearance card must follow the language card");

        int cardEnd = html.indexOf("</section>", cardStart);
        assertTrue(cardEnd > cardStart);
        String card = html.substring(cardStart, cardEnd);

        assertTrue(card.contains("data-bd-theme-option=\"light\""), "Light option missing");
        assertTrue(card.contains("data-bd-theme-option=\"dark\""), "Dark option missing");
        assertTrue(card.contains("data-bd-theme-option=\"system\""), "System option missing");
        assertTrue(card.contains(">Light<"), "Light label missing");
        assertTrue(card.contains(">Dark<"), "Dark label missing");
        assertTrue(card.contains(">System<"), "System label missing");
    }

    @Test
    void billingLinkIsHiddenAcrossShellWhenPricingIsOff() throws Exception {
        for (String path : new String[]{"/app/dashboard", "/app/projects", "/app/templates",
                "/app/reminders", "/app/settings"}) {
            mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("/app/billing"))));
        }
    }

    /**
     * The app shell must never reserve a screen of flow height: the desktop
     * sidebar is fixed, the mobile bar is sticky and <main> starts at the top.
     */
    @Test
    void appShellKeepsMainAtTheTopOfThePage() throws Exception {
        Long templateId = templateRepository
                .findAccessibleNonAdhoc(userRepository.findByEmail(OWNER_EMAIL).orElseThrow().getId())
                .get(0).getId();

        String[] paths = {
                "/app/dashboard",
                "/app/projects",
                "/app/projects/new",
                "/app/projects/" + project.getId(),
                "/app/projects/" + project.getId() + "/edit",
                "/app/projects/" + project.getId() + "/fields",
                "/app/projects/" + project.getId() + "/link",
                "/app/templates",
                "/app/templates/" + templateId,
                "/app/templates/" + templateId + "/edit",
                "/app/reminders",
                "/app/settings"
        };

        for (String path : paths) {
            String html = mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            assertFalse(html.contains("<div class=\"min-h-screen\">"),
                    path + " must not wrap the shell in a 100vh-tall block");

            assertTrue(html.contains("aside.bd-app-sidebar"),
                    path + " must ship the explicit sidebar CSS");
            assertTrue(html.contains("div.bd-app-topbar"),
                    path + " must ship the explicit mobile bar CSS");
            assertTrue(html.contains("body.bd-app-body"),
                    path + " must offset the content column with body padding");
            assertTrue(html.contains("padding-left: 15rem"),
                    path + " must push content right by exactly the sidebar width");
            assertTrue(html.contains("position: fixed"),
                    path + " desktop sidebar must be fixed");
            assertTrue(html.contains("width: 15rem"),
                    path + " desktop sidebar must be 15rem wide");
            assertTrue(html.contains("z-index: 30"),
                    path + " desktop sidebar must sit at z-index 30");

            assertTrue(html.contains("class=\"bd-app-sidebar"), path + " sidebar class missing");
            assertTrue(html.contains("class=\"bd-app-topbar"), path + " mobile bar class missing");

            int asideIdx = html.indexOf("<aside class=\"bd-app-sidebar");
            int mainIdx = html.indexOf("<main class=");
            int topbarIdx = html.indexOf("data-bd-mobile-nav");
            assertTrue(asideIdx > 0, path + " must render the sidebar");
            assertTrue(mainIdx > asideIdx, path + " <main> must follow the sidebar, not a spacer");
            assertTrue(topbarIdx > 0 && topbarIdx < mainIdx, path + " mobile bar must precede <main>");
            assertTrue(html.substring(mainIdx).contains("</main>"), path + " <main> must be closed");
        }
    }

    @Test
    void appShellMobileMenuStartsCollapsed() throws Exception {
        String html = mockMvc.perform(get("/app/dashboard"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertTrue(html.contains("data-bd-mobile-panel class=\"hidden"),
                "The mobile menu panel must start hidden so it adds no height");
        assertTrue(html.contains("sticky top-0"),
                "The mobile top bar must be sticky, not a full-height spacer");
        assertTrue(html.contains("data-bd-mobile-lang"),
                "The mobile language switch must stay in the top bar");
        assertTrue(html.contains("data-bd-mobile-toggle"),
                "The mobile menu toggle must stay wired to mobileNavScript");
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
    void dashboardAndProjectsRenderProgressRowsAndQuickStartCard() throws Exception {
        for (String path : new String[]{"/app/dashboard", "/app/projects"}) {
            mockMvc.perform(get(path))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("data-bd-progress")))
                    .andExpect(content().string(containsString("h-1.5 flex-1 rounded-full bg-slate-100")))
                    .andExpect(content().string(containsString("bg-emerald-600")))
                    .andExpect(content().string(containsString("0/1 items")))
                    .andExpect(content().string(containsString("border-2 border-dashed border-slate-200")))
                    .andExpect(content().string(containsString("+ Start a new brief")))
                    .andExpect(content().string(containsString("data-bd-modal-open")));
        }
    }

    @Test
    void dashboardAndProjectsRenderNewProjectModalWithTemplates() throws Exception {
        for (String path : new String[]{"dashboard", "projects"}) {
            mockMvc.perform(get("/app/" + path))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("data-bd-modal-root")))
                    .andExpect(content().string(containsString("data-bd-modal-panel")))
                    .andExpect(content().string(containsString("max-h-[90vh]")))
                    .andExpect(content().string(containsString("grid grid-cols-1 sm:grid-cols-2 gap-3")))
                    .andExpect(content().string(containsString("Blank brief")))
                    .andExpect(content().string(containsString("Brand Checklist")))
                    .andExpect(content().string(containsString("1 items")))
                    .andExpect(content().string(containsString("name=\"dueDate\"")))
                    .andExpect(content().string(containsString("name=\"templateId\"")))
                    .andExpect(content().string(containsString("value=\"BLANK\"")))
                    .andExpect(content().string(containsString("action=\"/app/projects/create\"")));
        }
    }

    @Test
    void modalCreatesProjectFromTemplateWithDueDate() throws Exception {
        Template template = templateRepository.findAccessibleNonAdhoc(
                userRepository.findByEmail(OWNER_EMAIL).orElseThrow().getId()).get(0);

        mockMvc.perform(post("/app/projects/create")
                        .with(csrf())
                        .param("name", "Modal Template Project")
                        .param("templateId", String.valueOf(template.getId()))
                        .param("dueDate", "2027-02-14")
                        .param("clientName", "Modal Client"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/app/projects/*/fields?setup=true"));

        Project created = projectRepository.findByUserIdOrderByCreatedAtDesc(
                        userRepository.findByEmail(OWNER_EMAIL).orElseThrow().getId()).stream()
                .filter(p -> "Modal Template Project".equals(p.getName()))
                .findFirst().orElseThrow();

        assertNotNull(created.getSlug());
        assertEquals("Modal Client", created.getClientName());
        assertEquals(LocalDate.of(2027, 2, 14), created.getDueDate());

        Template copied = templateRepository.findByIdWithFieldsAndUser(created.getTemplate().getId())
                .orElseThrow();
        assertEquals(1, copied.getFields().size());
        assertEquals("Logo files", copied.getFields().get(0).getLabel());
        assertEquals(OWNER_EMAIL, copied.getUser().getEmail());
    }

    @Test
    void modalCreatesBlankBriefProject() throws Exception {
        mockMvc.perform(post("/app/projects/create")
                        .with(csrf())
                        .param("name", "Blank Brief Project")
                        .param("templateId", "BLANK"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/app/projects/*/fields?setup=true"));

        Project created = projectRepository.findByUserIdOrderByCreatedAtDesc(
                        userRepository.findByEmail(OWNER_EMAIL).orElseThrow().getId()).stream()
                .filter(p -> "Blank Brief Project".equals(p.getName()))
                .findFirst().orElseThrow();

        assertNull(created.getDueDate());

        Template copied = templateRepository.findByIdWithFieldsAndUser(created.getTemplate().getId())
                .orElseThrow();
        assertEquals(1, copied.getFields().size());
        assertEquals("Your brief", copied.getFields().get(0).getLabel());
    }

    @Test
    void modalRejectsInvalidDueDate() throws Exception {
        mockMvc.perform(post("/app/projects/create")
                        .with(csrf())
                        .param("name", "Bad Date Project")
                        .param("templateId", "BLANK")
                        .param("dueDate", "14-02-2027"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/app/projects"));

        assertTrue(projectRepository.findByUserIdOrderByCreatedAtDesc(
                        userRepository.findByEmail(OWNER_EMAIL).orElseThrow().getId()).stream()
                .noneMatch(p -> "Bad Date Project".equals(p.getName())));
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
    void projectDetailRendersHeaderProgressShareAndDownloadActions() throws Exception {
        String html = mockMvc.perform(get("/app/projects/" + project.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("/app/billing"))))
                .andExpect(content().string(containsString("data-bd-progress")))
                .andExpect(content().string(containsString("h-1.5 w-full rounded-full bg-slate-100")))
                .andExpect(content().string(containsString("bg-emerald-600")))
                .andExpect(content().string(containsString("0/1 items")))
                .andExpect(content().string(containsString("target=\"_blank\"")))
                .andExpect(content().string(containsString("rel=\"noopener\"")))
                .andExpect(content().string(containsString("data-bd-share-popover")))
                .andExpect(content().string(containsString("data-bd-share-toggle")))
                .andExpect(content().string(containsString("data-bd-reminder-toggle")))
                .andExpect(content().string(containsString("data-bd-due-input")))
                .andExpect(content().string(containsString("data-bd-due-badge")))
                .andExpect(content().string(containsString("share-settings")))
                .andExpect(content().string(containsString("Preview")))
                .andExpect(content().string(containsString("Share")))
                .andExpect(content().string(containsString("Download all")))
                .andReturn().getResponse().getContentAsString();

        // The detail handler assigns a slug on demand, so preview/share always work.
        assertTrue(html.contains("/p/"), "Preview must point at the short portal link");

        // No uploads yet: the download action must be disabled instead of 404ing.
        assertTrue(html.contains("cursor-not-allowed"),
                "Download all must render as a disabled button without content");
        assertFalse(html.contains("/download-all\""),
                "No download-all link may be rendered before the client submits something");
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
