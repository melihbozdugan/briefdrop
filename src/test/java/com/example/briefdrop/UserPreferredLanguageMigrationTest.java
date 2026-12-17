package com.example.briefdrop;

import com.example.briefdrop.entity.User;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;

@SpringBootTest
@ActiveProfiles("test")
class UserPreferredLanguageMigrationTest {

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private UserRepository userRepository;

    @Test
    void v20MigrationAddsNullablePreferredLanguageColumnOnH2PostgresMode() throws Exception {
        jdbcTemplate.execute("ALTER TABLE users DROP COLUMN IF EXISTS preferred_language");
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection,
                new ClassPathResource("db/migration/V20__add_user_preferred_language.sql"));
        }

        String tableName = jdbcTemplate.queryForObject(
            "SELECT TABLE_NAME FROM INFORMATION_SCHEMA.COLUMNS "
                + "WHERE UPPER(COLUMN_NAME) = 'PREFERRED_LANGUAGE' AND UPPER(TABLE_NAME) = 'USERS'",
            String.class);
        assertNotNull(tableName, "preferred_language column must exist after V20");

        Integer length = jdbcTemplate.queryForObject(
            "SELECT CHARACTER_MAXIMUM_LENGTH FROM INFORMATION_SCHEMA.COLUMNS "
                + "WHERE UPPER(COLUMN_NAME) = 'PREFERRED_LANGUAGE' AND UPPER(TABLE_NAME) = 'USERS'",
            Integer.class);
        assertEquals(10, length);
        String nullable = jdbcTemplate.queryForObject(
            "SELECT IS_NULLABLE FROM INFORMATION_SCHEMA.COLUMNS "
                + "WHERE UPPER(COLUMN_NAME) = 'PREFERRED_LANGUAGE' AND UPPER(TABLE_NAME) = 'USERS'",
            String.class);
        assertEquals("YES", nullable);

        User user = new User("v20-" + UUID.randomUUID() + "@briefdrop.test", "{noop}secret", "V20 User");
        user.setPreferredLanguage("tr");
        User saved = userRepository.save(user);
        assertEquals("tr", userRepository.findById(saved.getId()).orElseThrow().getPreferredLanguage());
    }
}
