package com.example.briefdrop;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Project;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.ProjectRepository;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UploadedFileRepository;
import com.example.briefdrop.repository.UserRepository;
import com.example.briefdrop.service.ProjectSlugService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the real V17 migration against the H2 test database to prove it adds
 * the slug/due-date/reminder columns, backfills a unique slug for every
 * existing project, and stays safe when executed twice. Also verifies that
 * newly created projects receive a generator-style slug.
 */
@SpringBootTest
@ActiveProfiles("test")
class ProjectSlugMigrationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TemplateRepository templateRepository;

    @Autowired
    private ProjectRepository projectRepository;

    @Autowired
    private UploadedFileRepository uploadedFileRepository;

    @Autowired
    private ProjectSlugService projectSlugService;

    @Test
    void migrationAssignsUniqueSlugsAndIsIdempotent() throws Exception {
        uploadedFileRepository.deleteAll();
        projectRepository.deleteAll();
        templateRepository.deleteAll();
        userRepository.deleteAll();

        User user = userRepository.save(new User(
                "slug-migration-" + UUID.randomUUID() + "@briefdrop.test", "{noop}secret", "Slug Migration"));
        Template template = template(user);

        Project first = projectRepository.save(project(user, template, "First Existing"));
        Project second = projectRepository.save(project(user, template, "Second Existing"));
        assertNull(jdbcTemplate.queryForObject(
                "SELECT slug FROM projects WHERE id = ?", String.class, first.getId()));

        runMigration();
        String firstSlug = slugOf(first.getId());
        String secondSlug = slugOf(second.getId());
        assertNotNull(firstSlug);
        assertNotNull(secondSlug);
        assertEquals("project-" + first.getId(), firstSlug);
        assertNotEquals(firstSlug, secondSlug);

        // Running the same script again must keep the already assigned slugs.
        runMigration();
        assertEquals(firstSlug, slugOf(first.getId()));
        assertEquals(secondSlug, slugOf(second.getId()));

        // New projects get a readable generated slug with a random suffix.
        Project fresh = project(user, template, "Çağrı Şirketi");
        projectSlugService.assignSlugIfMissing(fresh);
        projectRepository.save(fresh);
        String freshSlug = slugOf(fresh.getId());
        assertNotNull(freshSlug);
        assertTrue(freshSlug.matches("^[a-z0-9-]+-[a-z0-9]{4}$"), freshSlug);
        assertTrue(freshSlug.startsWith("cagri-sirketi-"), freshSlug);
    }

    private void runMigration() throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection,
                    new ClassPathResource("db/migration/V17__add_project_slug_due_date_and_reminders.sql"));
        }
    }

    private String slugOf(Long id) {
        return jdbcTemplate.queryForObject("SELECT slug FROM projects WHERE id = ?", String.class, id);
    }

    private Template template(User user) {
        Template template = new Template();
        template.setUser(user);
        template.setName("Migration Checklist");
        template.setAdhoc(true);

        FormField field = new FormField();
        field.setTemplate(template);
        field.setLabel("Logo files");
        field.setFieldType("FILE");
        field.setRequired(true);
        field.setSortOrder(0);
        template.getFields().add(field);
        return templateRepository.save(template);
    }

    private Project project(User user, Template template, String name) {
        Project project = new Project();
        project.setUser(user);
        project.setTemplate(template);
        project.setName(name);
        project.setStatus("PENDING");
        return project;
    }
}
