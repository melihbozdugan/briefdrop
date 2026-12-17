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
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = FileTypePickerRenderTest.OWNER_EMAIL, roles = "USER")
class FileTypePickerRenderTest {

    static final String OWNER_EMAIL = "picker-owner@briefdrop.test";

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

    private User owner;
    private Template template;
    private Project project;

    @BeforeEach
    void seedData() {
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();

        owner = userRepository.save(new User(OWNER_EMAIL, "{noop}secret", "Picker Owner"));

        template = new Template();
        template.setUser(owner);
        template.setName("Picker Template");
        template.setAdhoc(true);
        FormField field = new FormField();
        field.setTemplate(template);
        field.setLabel("Brand assets");
        field.setFieldType("FILE");
        field.setRequired(true);
        field.setSortOrder(0);
        field.setAllowedFileTypes("pdf,png,jpg,svg");
        template.getFields().add(field);
        template = templateRepository.save(template);

        Project seeded = new Project();
        seeded.setUser(owner);
        seeded.setTemplate(template);
        seeded.setName("Picker Project");
        seeded.setStatus("IN_PROGRESS");
        seeded.setSlug("picker-project");
        project = projectRepository.save(seeded);
    }

    @Test
    void templateFormRendersIconPickerWithCategoryChips() throws Exception {
        mockMvc.perform(get("/app/templates/new"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("data-bd-file-type-picker")))
            .andExpect(content().string(containsString("name=\"fieldFileTypes\"")))
            .andExpect(content().string(containsString("data-bd-ftp-preset=\"all\"")))
            .andExpect(content().string(containsString("data-bd-ftp-preset=\"documents\"")))
            .andExpect(content().string(containsString("data-bd-ftp-preset=\"images\"")))
            .andExpect(content().string(containsString("data-bd-ftp-preset=\"sheets\"")))
            .andExpect(content().string(containsString("data-bd-ftp-chip data-ext=\"pdf\"")))
            .andExpect(content().string(containsString("data-bd-ftp-chip data-ext=\"xlsx\"")))
            .andExpect(content().string(containsString("data-bd-ftp-chip data-ext=\"psd\"")))
            .andExpect(content().string(containsString("data-bd-ftp-chip data-ext=\"mov\"")))
            .andExpect(content().string(containsString("data-bd-ftp-chip data-ext=\"rar\"")))
            .andExpect(content().string(containsString("bd-ftp-chip")))
            .andExpect(content().string(containsString("data-bd-ftp-custom")));
    }

    @Test
    void templateEditPreservesExistingCommaSeparatedAllowedFileTypes() throws Exception {
        mockMvc.perform(get("/app/templates/" + template.getId() + "/edit"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("data-bd-file-type-picker")))
            .andExpect(content().string(containsString("value=\"pdf,png,jpg,svg\"")))
            .andExpect(content().string(containsString("data-bd-ftp-input")));

        // Template update is blocked while a project still references it.
        projectRepository.deleteAll();

        mockMvc.perform(post("/app/templates/" + template.getId() + "/edit")
                .with(csrf())
                .param("name", "Picker Template")
                .param("fieldLabel", "Brand assets")
                .param("fieldType", "FILE")
                .param("fieldDesc", "")
                .param("fieldPlaceholder", "")
                .param("fieldMaxCount", "1")
                .param("fieldMaxSize", "10")
                .param("fieldFileTypes", "pdf,png,svg,zip"))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/app/templates/" + template.getId()));

        Template reloaded = templateRepository.findByIdWithFieldsAndUser(template.getId()).orElseThrow();
        assertEquals("pdf,png,svg,zip", reloaded.getFields().get(0).getAllowedFileTypes());
    }

    @Test
    void projectFieldsPageRendersPickerAndPreservesCommaSeparatedValue() throws Exception {
        mockMvc.perform(get("/app/projects/" + project.getId() + "/fields").param("setup", "true"))
            .andExpect(status().isOk())
            .andExpect(content().string(containsString("data-bd-file-type-picker")))
            .andExpect(content().string(containsString("value=\"pdf,png,jpg,svg\"")))
            .andExpect(content().string(containsString("data-bd-ftp-chip data-ext=\"pdf\"")))
            .andExpect(content().string(containsString("data-bd-ftp-preset=\"documents\"")));

        mockMvc.perform(post("/app/projects/" + project.getId() + "/fields")
                .with(csrf())
                .param("setup", "true")
                .param("fieldLabel", "Brand assets")
                .param("fieldType", "FILE")
                .param("fieldDesc", "")
                .param("fieldRequired", "true")
                .param("fieldMaxSize", "10")
                .param("fieldFileTypes", "pdf,png,jpg"))
            .andExpect(status().is3xxRedirection());

        Template reloaded = templateRepository.findByIdWithFieldsAndUser(project.getTemplate().getId()).orElseThrow();
        assertEquals("pdf,png,jpg", reloaded.getFields().get(0).getAllowedFileTypes());
    }
}
