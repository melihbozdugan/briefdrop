package com.example.briefdrop;

import com.example.briefdrop.entity.FormField;
import com.example.briefdrop.entity.Template;
import com.example.briefdrop.entity.User;
import com.example.briefdrop.repository.TemplateRepository;
import com.example.briefdrop.repository.UserRepository;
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
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Runs the real V16 migration statement against the test database and proves it
 * only clears field descriptions that belong to system (ready-made) templates.
 */
@SpringBootTest
@ActiveProfiles("test")
class SystemTemplateDescriptionMigrationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private TemplateRepository templateRepository;

    @Test
    void migrationClearsOnlySystemTemplateDescriptions() throws Exception {
        User user = userRepository.save(new User(
                "migration-" + UUID.randomUUID() + "@briefdrop.test", "{noop}secret", "Migration Test"));

        Template systemTemplate = templateRepository.save(
                template(null, true, "System Template " + UUID.randomUUID(), "System rule"));
        Long systemFieldId = systemTemplate.getFields().get(0).getId();

        Template userTemplate = templateRepository.save(
                template(user, false, "User Template " + UUID.randomUUID(), "My own rule"));
        Long userFieldId = userTemplate.getFields().get(0).getId();

        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection,
                    new ClassPathResource("db/migration/V16__clear_system_template_field_descriptions.sql"));
        }

        assertNull(jdbcTemplate.queryForObject(
                "SELECT description FROM form_fields WHERE id = ?", String.class, systemFieldId));
        assertEquals("My own rule", jdbcTemplate.queryForObject(
                "SELECT description FROM form_fields WHERE id = ?", String.class, userFieldId));
    }

    private Template template(User user, boolean isDefault, String name, String description) {
        Template template = new Template();
        template.setUser(user);
        template.setDefault(isDefault);
        template.setName(name);

        FormField field = new FormField();
        field.setTemplate(template);
        field.setLabel("Company Logo");
        field.setFieldType("FILE");
        field.setRequired(true);
        field.setDescription(description);
        field.setSortOrder(0);
        template.getFields().add(field);
        return template;
    }
}
