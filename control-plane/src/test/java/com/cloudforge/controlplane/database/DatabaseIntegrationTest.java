package com.cloudforge.controlplane.database;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class DatabaseIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private DataSource dataSource;

    @Test
    void databaseConnectionShouldBeAvailable() {

        Integer result = jdbcTemplate.queryForObject(
            "SELECT 1",
            Integer.class
        );

        assertEquals(1, result);
    }

    @Test
    void applicationShouldConnectToTestDatabase() {

        String databaseName = jdbcTemplate.queryForObject(
            "SELECT current_database()",
            String.class
        );

        assertEquals("cloudforge_test", databaseName);
    }

    @Test
    void databaseShouldBePostgreSQL() throws SQLException {

        try (Connection connection = dataSource.getConnection()) {

            String databaseProduct = connection
                .getMetaData()
                .getDatabaseProductName();

            assertEquals("PostgreSQL", databaseProduct);
        }
    }

    @Test
    void flywaySchemaHistoryShouldExist() {

        Boolean exists = jdbcTemplate.queryForObject(
            """
            SELECT EXISTS (
                SELECT 1
                FROM information_schema.tables
                WHERE table_schema = 'public'
                AND table_name = 'flyway_schema_history'
            )
            """,
            Boolean.class
        );

        assertTrue(Boolean.TRUE.equals(exists));
    }

    @Test
    void databaseSessionTimezoneShouldBeUtc() {

        String timezone = jdbcTemplate.queryForObject(
            "SHOW TIME ZONE",
            String.class
        );

        assertEquals("UTC", timezone);
    }
}
