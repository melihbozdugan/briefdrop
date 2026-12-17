package com.example.briefdrop;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LanguagePreferenceIntegrationTest {

    private static final String SETTINGS_EMAIL = "lang-settings@briefdrop.test";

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
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void cleanData() {
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void registerPersistsTurkishFromAcceptLanguage() throws Exception {
        mockMvc.perform(post("/register")
                .with(csrf())
                .header("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8")
                .param("fullName", "Dil Kullanici")
                .param("email", "lang-register@briefdrop.test")
                .param("password", "secret123"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/login"));

        User saved = userRepository.findByEmail("lang-register@briefdrop.test").orElseThrow();
        assertEquals("tr", saved.getPreferredLanguage());
    }

    @Test
    void freshLoginWithoutCookieUsesSavedLanguage() throws Exception {
        User user = new User("lang-login@briefdrop.test", passwordEncoder.encode("secret123"), "Lang Login");
        user.setPreferredLanguage("tr");
        userRepository.save(user);

        MvcResult login = mockMvc.perform(post("/login")
                .with(csrf())
                .param("username", "lang-login@briefdrop.test")
                .param("password", "secret123"))
            .andExpect(status().is3xxRedirection())
            .andReturn();

        MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
        assertNotNull(session, "Successful login must create an authenticated session");

        mockMvc.perform(get("/app/settings").session(session))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("<html lang=\"tr\"")));
    }

    @Test
    @WithMockUser(username = SETTINGS_EMAIL, roles = "USER")
    void loggedInLangParameterUpdatesDatabaseAndSetsCookie() throws Exception {
        User user = new User(SETTINGS_EMAIL, "{noop}secret", "Lang Settings");
        user.setPreferredLanguage("tr");
        userRepository.save(user);

        MvcResult result = mockMvc.perform(get("/app/settings").param("lang", "en"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("<html lang=\"en\"")))
            .andReturn();

        User reloaded = userRepository.findByEmail(SETTINGS_EMAIL).orElseThrow();
        assertEquals("en", reloaded.getPreferredLanguage());

        List<String> cookies = result.getResponse().getHeaders("Set-Cookie");
        String langCookie = cookies.stream()
            .filter(cookie -> cookie.startsWith("bd_lang=en"))
            .findFirst()
            .orElse(null);
        assertNotNull(langCookie, "?lang=en must set the bd_lang cookie: " + cookies);
        assertTrue(langCookie.contains("Max-Age=31536000"), "Cookie should persist for one year: " + langCookie);
        assertTrue(langCookie.contains("Path=/"), "Cookie path must be /: " + langCookie);
        assertTrue(langCookie.contains("SameSite=Lax"), "Cookie must be SameSite=Lax: " + langCookie);
        assertTrue(langCookie.contains("HttpOnly"), "Cookie must be HttpOnly: " + langCookie);
    }

    @Test
    void anonymousPortalUsesAcceptLanguageWithoutSettingLanguageCookie() throws Exception {
        User owner = userRepository.save(new User("lang-portal@briefdrop.test", "{noop}secret", "Portal Owner"));
        Template template = new Template();
        template.setUser(owner);
        template.setName("Portal Lang Checklist");
        template.setAdhoc(true);
        FormField fileField = new FormField();
        fileField.setTemplate(template);
        fileField.setLabel("Logo files");
        fileField.setFieldType("FILE");
        fileField.setRequired(true);
        fileField.setSortOrder(0);
        template.getFields().add(fileField);
        templateRepository.save(template);

        Project project = new Project();
        project.setUser(owner);
        project.setTemplate(template);
        project.setName("Portal Lang Project");
        project.setStatus("IN_PROGRESS");
        project.setSlug("portal-lang-project");
        project = projectRepository.save(project);

        MvcResult turkish = mockMvc.perform(get("/portal/" + project.getMagicToken())
                .header("Accept-Language", "tr-TR,tr;q=0.9,en;q=0.8"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("<html lang=\"tr\"")))
            .andExpect(content().string(containsString("Dosya Se")))
            .andReturn();
        assertFalse(turkish.getResponse().getHeaders("Set-Cookie").stream()
                .anyMatch(cookie -> cookie.startsWith("bd_lang=")),
            "Accept-Language must not persist a bd_lang cookie");

        mockMvc.perform(get("/portal/" + project.getMagicToken())
                .header("Accept-Language", "en-US,en;q=0.9"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("<html lang=\"en\"")))
            .andExpect(content().string(containsString("Choose File")));
    }
}
