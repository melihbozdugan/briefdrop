package com.example.briefdrop;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.UploadedFile;
import com.example.briefdrop.entity.User;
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

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Covers the per-project brief field editor: the two-step creation flow,
 * ad-hoc copying, upload-safe edits and ownership enforcement.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@WithMockUser(username = "fields-owner@briefdrop.test", roles = "USER")
class ProjectFieldsEditorTest {

    private static final String OWNER_EMAIL = "fields-owner@briefdrop.test";
    private static final String OTHER_EMAIL = "fields-other@briefdrop.test";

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

    @MockitoBean
    private LimitService limitService;

    private User owner;
    private User other;
    private Template sharedTemplate;
    private Template ownerTemplate;

    @BeforeEach
    void seedData() {
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();

        owner = userRepository.save(new User(OWNER_EMAIL, "{noop}secret", "Fields Owner"));
        other = userRepository.save(new User(OTHER_EMAIL, "{noop}secret", "Fields Other"));

        // A reusable, library-visible template (as a system template has no owner).
        sharedTemplate = new Template();
        sharedTemplate.setName("Shared Media Kit");
        sharedTemplate.setDefault(false);
        sharedTemplate.setAdhoc(false);
        FormField sharedField = new FormField();
        sharedField.setTemplate(sharedTemplate);
        sharedField.setLabel("Logo files");
        sharedField.setFieldType("FILE");
        sharedField.setRequired(true);
        sharedField.setSortOrder(0);
        sharedTemplate.getFields().add(sharedField);
        sharedTemplate = templateRepository.save(sharedTemplate);

        ownerTemplate = new Template();
        ownerTemplate.setUser(owner);
        ownerTemplate.setName("Owner Shared Checklist");
        ownerTemplate.setDefault(false);
        ownerTemplate.setAdhoc(false);
        FormField first = new FormField();
        first.setTemplate(ownerTemplate);
        first.setLabel("Tagline");
        first.setFieldType("TEXT");
        first.setRequired(true);
        first.setSortOrder(0);
        ownerTemplate.getFields().add(first);
        FormField second = new FormField();
        second.setTemplate(ownerTemplate);
        second.setLabel("Extra notes");
        second.setFieldType("TEXT");
        second.setRequired(false);
        second.setSortOrder(1);
        ownerTemplate.getFields().add(second);
        ownerTemplate = templateRepository.save(ownerTemplate);

        when(limitService.canCreateProject(any())).thenReturn(true);
    }

    @Test
    void creatingFromTemplateRedirectsToFieldEditorAndNeverTouchesTheSourceTemplate() throws Exception {
        mockMvc.perform(post("/app/projects/create")
                        .with(csrf())
                        .param("name", "Campaign Launch")
                        .param("templateId", String.valueOf(sharedTemplate.getId())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/app/projects/*/fields?setup=true"));

        Project project = latestProjectFor(owner);
        assertNotEquals(sharedTemplate.getId(), project.getTemplate().getId(),
                "A project must never be bound directly to a library template");
        Template projectTemplate = templateWithFields(project);
        assertTrue(projectTemplate.isAdhoc());
        assertEquals(1, projectTemplate.getFields().size());

        mockMvc.perform(get("/app/projects/" + project.getId() + "/fields").param("setup", "true"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Brief fields")))
                .andExpect(content().string(containsString("Save &amp; Get Share Link")))
                .andExpect(content().string(containsString("Logo files")));

        // Remove the copied field and add a brand-new one.
        mockMvc.perform(post("/app/projects/" + project.getId() + "/fields")
                        .with(csrf())
                        .param("setup", "true")
                        .param("fieldLabel", "Moodboard references")
                        .param("fieldType", "URL")
                        .param("fieldDesc", "Three inspiration links")
                        .param("fieldRequired", "true")
                        .param("fieldMaxSize", "10")
                        .param("fieldFileTypes", ""))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/app/projects/" + project.getId() + "/link"));

        Template source = templateRepository.findByIdWithFieldsAndUser(sharedTemplate.getId()).orElseThrow();
        assertEquals(1, source.getFields().size(), "The library template's fields must stay untouched");
        assertEquals("Logo files", source.getFields().get(0).getLabel());

        Project updated = projectRepository.findByIdAndUserId(project.getId(), owner.getId()).orElseThrow();
        Template updatedTemplate = templateWithFields(updated);
        assertTrue(updatedTemplate.isAdhoc());
        assertEquals(1, updatedTemplate.getFields().size());
        assertEquals("Moodboard references", updatedTemplate.getFields().get(0).getLabel());
        assertEquals("URL", updatedTemplate.getFields().get(0).getFieldType());

        mockMvc.perform(get("/app/templates"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Moodboard references"))));
    }

    @Test
    void blankBriefProjectCanGainCustomFieldsAndReachesTheShareLink() throws Exception {
        mockMvc.perform(post("/app/projects/create")
                        .with(csrf())
                        .param("name", "Blank Campaign")
                        .param("templateId", "BLANK"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("/app/projects/*/fields?setup=true"));

        Project project = latestProjectFor(owner);
        Template createdTemplate = templateWithFields(project);
        assertTrue(createdTemplate.isAdhoc());
        assertEquals("Your brief", createdTemplate.getFields().get(0).getLabel());

        mockMvc.perform(post("/app/projects/" + project.getId() + "/fields")
                        .with(csrf())
                        .param("setup", "true")
                        .param("fieldLabel", "Homepage copy")
                        .param("fieldType", "LONG_TEXT")
                        .param("fieldDesc", "Full homepage text")
                        .param("fieldRequired", "true")
                        .param("fieldMaxSize", "999")
                        .param("fieldFileTypes", "")
                        .param("fieldLabel", "Brand color")
                        .param("fieldType", "TEXT")
                        .param("fieldDesc", "Hex code")
                        .param("fieldRequired", "false")
                        .param("fieldMaxSize", "not-a-number")
                        .param("fieldFileTypes", ""))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/app/projects/" + project.getId() + "/link"));

        Project updated = projectRepository.findByIdAndUserId(project.getId(), owner.getId()).orElseThrow();
        List<FormField> fields = templateWithFields(updated).getFields();
        assertEquals(2, fields.size());
        assertEquals("Homepage copy", fields.get(0).getLabel());
        assertEquals("LONG_TEXT", fields.get(0).getFieldType());
        assertEquals(500, fields.get(0).getMaxFileSizeMb(), "maxSize must be clamped to 500 MB");
        assertEquals("Brand color", fields.get(1).getLabel());
        assertFalse(fields.get(1).isRequired());
        assertEquals(10, fields.get(1).getMaxFileSizeMb(), "invalid maxSize falls back to 10 MB");
    }

    @Test
    void editingFromProjectDetailDetachesLegacyTemplateAndKeepsUploads() throws Exception {
        Project project = new Project();
        project.setUser(owner);
        project.setTemplate(ownerTemplate);
        project.setName("Legacy Project");
        project = projectRepository.save(project);

        FormField uploadedField = ownerTemplate.getFields().get(0);
        Long originalFieldId = uploadedField.getId();
        UploadedFile upload = new UploadedFile();
        upload.setProject(project);
        upload.setFormField(uploadedField);
        upload.setTextValue("Our new tagline");
        upload = uploadedFileRepository.save(upload);

        mockMvc.perform(get("/app/projects/" + project.getId() + "/fields"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Tagline")))
                .andExpect(content().string(containsString("cannot be deleted")))
                .andExpect(content().string(containsString("Save Changes")))
                .andExpect(content().string(not(containsString("Save &amp; Get Share Link"))));

        // Only the second field is submitted: the uploaded first field is
        // intentionally omitted and must be kept instead of hitting an FK 500.
        Long secondFieldId = ownerTemplate.getFields().get(1).getId();
        mockMvc.perform(post("/app/projects/" + project.getId() + "/fields")
                        .with(csrf())
                        .param("fieldId", String.valueOf(secondFieldId))
                        .param("fieldLabel", "Extra notes updated")
                        .param("fieldType", "TEXT")
                        .param("fieldDesc", "")
                        .param("fieldRequired", "false")
                        .param("fieldMaxSize", "10")
                        .param("fieldFileTypes", ""))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/app/projects/" + project.getId()));

        Project updated = projectRepository.findByIdAndUserId(project.getId(), owner.getId()).orElseThrow();
        Template detachedTemplate = templateWithFields(updated);
        assertTrue(detachedTemplate.isAdhoc(),
                "Legacy projects must be detached into a private ad-hoc template");
        assertNotEquals(ownerTemplate.getId(), detachedTemplate.getId());

        Template source = templateRepository.findByIdWithFieldsAndUser(ownerTemplate.getId()).orElseThrow();
        assertEquals(2, source.getFields().size(), "The shared user template must stay intact");

        UploadedFile reloaded = uploadedFileRepository.findByIdWithVerificationContext(upload.getId()).orElseThrow();
        assertNotNull(reloaded.getFormField());
        assertNotEquals(originalFieldId, reloaded.getFormField().getId(),
                "The upload must be re-pointed at the ad-hoc copy of the field");
        assertEquals("Tagline", reloaded.getFormField().getLabel());

        List<FormField> fields = templateWithFields(updated).getFields();
        assertEquals(2, fields.size(), "The field with a client upload must be preserved");
        assertTrue(fields.stream().anyMatch(f -> "Tagline".equals(f.getLabel())));
        assertTrue(fields.stream().anyMatch(f -> "Extra notes updated".equals(f.getLabel())));

        mockMvc.perform(get("/app/projects/" + project.getId()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Our new tagline")));
    }

    @Test
    void anotherUserCannotReadOrWriteProjectFields() throws Exception {
        Project project = new Project();
        project.setUser(other);
        project.setTemplate(sharedTemplate);
        project.setName("Other Secret Project");
        Project otherProject = projectRepository.save(project);

        mockMvc.perform(get("/app/projects/" + otherProject.getId() + "/fields"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/app/projects/" + otherProject.getId() + "/fields")
                        .with(csrf())
                        .param("fieldLabel", "Hijacked field")
                        .param("fieldType", "TEXT")
                        .param("fieldRequired", "true")
                        .param("fieldMaxSize", "10")
                        .param("fieldFileTypes", ""))
                .andExpect(status().isNotFound());

        Template source = templateRepository.findByIdWithFieldsAndUser(sharedTemplate.getId()).orElseThrow();
        assertEquals("Logo files", source.getFields().get(0).getLabel());
        Project untouched = projectRepository.findById(otherProject.getId()).orElseThrow();
        assertEquals(sharedTemplate.getId(), untouched.getTemplate().getId());
    }

    private Project latestProjectFor(User user) {
        return projectRepository.findByUserIdOrderByCreatedAtDesc(user.getId()).stream()
                .findFirst().orElseThrow();
    }

    private Template templateWithFields(Project project) {
        return templateRepository.findByIdWithFieldsAndUser(project.getTemplate().getId()).orElseThrow();
    }
}
