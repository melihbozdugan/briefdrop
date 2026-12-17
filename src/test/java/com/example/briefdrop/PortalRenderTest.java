package com.example.briefdrop;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Renders the public magic-link portal through the real Thymeleaf engine to
 * guarantee the file upload control is localised and no mojibake leaks out.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PortalRenderTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TemplateRepository templateRepository;

    @Autowired
    private ProjectRepository projectRepository;

    private Project project;

    @BeforeEach
    void seedData() {
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();

        User user = userRepository.save(new User("agency@briefdrop.test", "{noop}secret", "Agency Owner"));

        Template template = new Template();
        template.setUser(user);
        template.setName("Portal Checklist");
        template.setAdhoc(true);

        FormField fileField = new FormField();
        fileField.setTemplate(template);
        fileField.setLabel("Logo files");
        fileField.setFieldType("FILE");
        fileField.setRequired(true);
        fileField.setSortOrder(0);
        template.getFields().add(fileField);

        FormField textField = new FormField();
        textField.setTemplate(template);
        textField.setLabel("Brand notes");
        textField.setFieldType("TEXT");
        textField.setRequired(false);
        textField.setSortOrder(1);
        template.getFields().add(textField);
        templateRepository.save(template);

        Project seeded = new Project();
        seeded.setUser(user);
        seeded.setTemplate(template);
        seeded.setName("Acme Portal");
        seeded.setStatus("IN_PROGRESS");
        seeded.setSlug("acme-portal");
        project = projectRepository.save(seeded);
    }

    @Test
    void portalRendersLocalisedUploadButton() throws Exception {
        mockMvc.perform(get("/portal/" + project.getMagicToken())
                        .header("Accept-Language", "en-US"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Acme Portal")))
                .andExpect(content().string(containsString("Choose File")))
                .andExpect(content().string(containsString("No file chosen")))
                .andExpect(content().string(containsString("data-bd-mobile-lang")))
                .andExpect(content().string(containsString("_csrf")))
                .andExpect(content().string(containsString("</html>")))
                .andExpect(content().string(not(containsString("/app/billing"))))
                .andExpect(content().string(not(containsString("Ã"))))
                .andExpect(content().string(not(containsString("â€"))));
    }

    @Test
    void portalRendersTwoColumnLayoutWithRingAndAiPanel() throws Exception {
        mockMvc.perform(get("/portal/" + project.getMagicToken()).param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("lg:grid-cols-12")))
                .andExpect(content().string(containsString("lg:col-span-8")))
                .andExpect(content().string(containsString("lg:col-span-4")))
                .andExpect(content().string(containsString("lg:sticky")))
                .andExpect(content().string(containsString("data-bd-ring")))
                .andExpect(content().string(containsString("data-bd-ring-percent")))
                .andExpect(content().string(containsString("data-bd-progress-bar")))
                .andExpect(content().string(containsString("AI Check")))
                .andExpect(content().string(containsString("As you upload files, AI will check them here live.")))
                .andExpect(content().string(containsString("Secure link")))
                .andExpect(content().string(containsString("data-bd-word-counter")))
                .andExpect(content().string(containsString("data-bd-word-count")))
                .andExpect(content().string(containsString("words")))
                .andExpect(content().string(not(containsString("Ã"))))
                .andExpect(content().string(not(containsString("â€"))));
    }

    @Test
    void portalRendersTurkishUploadButton() throws Exception {
        mockMvc.perform(get("/portal/" + project.getMagicToken()).param("lang", "tr"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Dosya Seç")))
                .andExpect(content().string(containsString("Dosya seçilmedi")))
                .andExpect(content().string(containsString("AI Kontrolü")))
                .andExpect(content().string(containsString("kelime")))
                .andExpect(content().string(containsString("Güvenli bağlantı")))
                .andExpect(content().string(not(containsString("Ã"))))
                .andExpect(content().string(not(containsString("â€"))));
    }

    @Test
    void shortPortalRendersDarkModeInfrastructure() throws Exception {
        mockMvc.perform(get("/p/acme-portal").param("lang", "en"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Acme Portal")))
                .andExpect(content().string(containsString("localStorage.getItem('bd_theme')")))
                .andExpect(content().string(containsString("prefers-color-scheme: dark")))
                .andExpect(content().string(containsString("classList.toggle('dark'")))
                .andExpect(content().string(containsString("html.dark")))
                .andExpect(content().string(containsString("color-scheme: dark")))
                .andExpect(content().string(containsString("data-bd-theme-toggle")));
    }

    @Test
    void unknownMagicTokenReturns404WithCleanInvalidPage() throws Exception {
        mockMvc.perform(get("/portal/does-not-exist").param("lang", "en"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Link Expired or Invalid")))
                .andExpect(content().string(not(containsString("Whitelabel Error Page"))));
    }

    @Test
    void unknownShortPortalSlugReturns404WithCleanInvalidPage() throws Exception {
        mockMvc.perform(get("/p/does-not-exist").param("lang", "en"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(containsString("Link Expired or Invalid")))
                .andExpect(content().string(not(containsString("Whitelabel Error Page"))));
    }

    @Test
    void unknownShortPortalSlugDoesNotEmitSessionCookie() throws Exception {
        mockMvc.perform(get("/p/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(result -> assertFalse(result.getResponse().containsHeader("Set-Cookie"),
                        "Invalid portal links must not create a session or emit Set-Cookie"));
    }
}
