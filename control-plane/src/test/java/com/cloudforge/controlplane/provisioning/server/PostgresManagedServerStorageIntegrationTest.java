package com.cloudforge.controlplane.provisioning.server;

import com.cloudforge.controlplane.provisioning.server.ManagedServerException.Reason;
import com.cloudforge.controlplane.security.SecretGenerator;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Measurement of database sizes on a real managed server, which
 * this test starts and removes. Run by
 * scripts/verify-managed-databases.sh.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@EnabledIfSystemProperty(
        named = "cloudforge.managed-postgres.enabled",
        matches = "true"
)
class PostgresManagedServerStorageIntegrationTest {

    private static final SecretGenerator SECRETS = new SecretGenerator();

    private static ManagedPostgresContainer container;

    @Autowired
    private JdbcTemplate platform;

    @BeforeAll
    static void start() throws Exception {
        container = ManagedPostgresContainer.start();
    }

    @AfterAll
    static void stop() throws Exception {
        if (container != null) {
            container.close();
        }
    }

    @Test
    void shouldMeasureWhatAProjectStores() throws Exception {

        ManagedObjects objects = newObjects();
        server().provision(objects);
        String password = SECRETS.generateSecret();
        server().issueCredentials(objects, password.toCharArray());

        long empty = server().databaseSizes().get(objects.databaseName());
        assertThat(empty).isPositive();

        try (Connection session = container.connect(
                objects.databaseName(),
                objects.roleName(),
                password
        );
                Statement statement = session.createStatement()) {
            statement.execute("CREATE TABLE events (body text)");
            statement.execute("INSERT INTO events"
                    + " SELECT md5(i::text) || repeat('x', 1000)"
                    + " FROM generate_series(1, 4000) AS i");
        }

        // About 4 MB more; the size is reported, not limited.
        assertThat(server().databaseSizes().get(objects.databaseName()))
                .isGreaterThan(empty + 3_000_000L);
    }

    @Test
    void shouldMeasureOnlyDatabasesThatCarryTheirOwnMarker()
            throws Exception {

        ManagedObjects provisioned = newObjects();
        server().provision(provisioned);
        ManagedObjects closed = newObjects();
        server().provision(closed);

        ManagedObjects unmarked = newObjects();
        ManagedObjects foreign = newObjects();

        try (Connection admin = container.superuser("postgres");
                Statement statement = admin.createStatement()) {

            statement.execute("CREATE DATABASE "
                    + unmarked.quotedDatabase());
            statement.execute("CREATE DATABASE "
                    + foreign.quotedDatabase());
            statement.execute("ALTER DATABASE " + foreign.quotedDatabase()
                    + " OWNER TO " + ManagedPostgresContainer.PROVISIONER);
            statement.execute("COMMENT ON DATABASE "
                    + foreign.quotedDatabase() + " IS '"
                    + newObjects().marker() + "'");

            // A database that is being deleted accepts no connection.
            statement.execute("ALTER DATABASE " + closed.quotedDatabase()
                    + " WITH ALLOW_CONNECTIONS false");

            long databases = count(admin, "SELECT COUNT(*) FROM pg_database");

            Map<String, Long> sizes = server().databaseSizes();

            assertThat(sizes)
                    .containsOnlyKeys(provisioned.databaseName());
            assertThat(sizes.get(provisioned.databaseName())).isPositive();

            // Nothing was changed to measure.
            assertThat(count(admin, "SELECT COUNT(*) FROM pg_database"))
                    .isEqualTo(databases);

            statement.execute("DROP DATABASE " + unmarked.quotedDatabase());
            statement.execute("DROP DATABASE " + foreign.quotedDatabase());
        }

        server().delete(closed);
        server().delete(provisioned);
        assertThat(server().databaseSizes()).doesNotContainKeys(
                provisioned.databaseName(),
                closed.databaseName()
        );
    }

    @Test
    void shouldRefuseThePlatformServerAndASuperuser() {

        PostgresManagedServer sameServer = new PostgresManagedServer(
                container.provisioner(),
                new JdbcTemplate(new DriverManagerDataSource(
                        "jdbc:postgresql://127.0.0.1:" + container.port()
                                + "/postgres",
                        "postgres",
                        container.superuser().server().password()
                ))
        );
        PostgresManagedServer superuser = new PostgresManagedServer(
                container.superuser(),
                platform
        );

        assertReason(sameServer, Reason.PLATFORM_SERVER);
        assertReason(superuser, Reason.ROLE_NOT_RESTRICTED);
    }

    // ========================================================
    // Helpers
    // ========================================================

    private PostgresManagedServer server() {
        return new PostgresManagedServer(container.provisioner(), platform);
    }

    private static ManagedObjects newObjects() {
        UUID id = UUID.randomUUID();
        String suffix = id.toString().replace("-", "");
        return new ManagedObjects(id, "cfdb_" + suffix, "cfrole_" + suffix);
    }

    private static void assertReason(
            PostgresManagedServer server,
            Reason reason
    ) {
        ManagedServerException failure = catchThrowableOfType(
                ManagedServerException.class,
                server::databaseSizes
        );
        assertThat(failure).as("expected %s", reason).isNotNull();
        assertThat(failure.getReason()).isEqualTo(reason);
    }

    private static long count(Connection connection, String sql)
            throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }
}
