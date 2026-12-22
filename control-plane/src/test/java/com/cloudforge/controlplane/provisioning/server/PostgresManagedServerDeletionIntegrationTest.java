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
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Deletion and inventory on a real managed server, which this test
 * starts and removes. Run by scripts/verify-managed-databases.sh.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@EnabledIfSystemProperty(
        named = "cloudforge.managed-postgres.enabled",
        matches = "true"
)
class PostgresManagedServerDeletionIntegrationTest {

    /** Statements of a complete deletion. */
    private static final int STATEMENTS = 4;

    /** Statements of a complete provisioning. */
    private static final int PROVISIONING_STATEMENTS = 9;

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
    void shouldEndAccessAndRemoveOnlyThisDatabase() throws Exception {

        ManagedObjects deleted = provisioned();
        ManagedObjects kept = provisioned();
        String deletedPassword = SECRETS.generateSecret();
        String keptPassword = SECRETS.generateSecret();

        server().issueCredentials(deleted, deletedPassword.toCharArray());
        server().issueCredentials(kept, keptPassword.toCharArray());

        try (Connection other = login(kept, keptPassword);
                Statement statement = other.createStatement()) {
            statement.execute("CREATE TABLE orders (id integer)");
            statement.execute("INSERT INTO orders VALUES (7)");
        }

        try (Connection session = login(deleted, deletedPassword);
                Statement statement = session.createStatement()) {

            statement.execute("SELECT 1");

            server().delete(deleted);

            SQLException ended = catchThrowableOfType(
                    SQLException.class,
                    () -> statement.execute("SELECT 1")
            );
            assertThat((Throwable) ended).isNotNull();
        }

        assertRemoved(deleted);

        // Repeated, there is nothing left to do.
        server().delete(deleted);
        assertRemoved(deleted);

        try (Connection other = login(kept, keptPassword)) {
            assertThat(single(other, "SELECT id FROM orders")).isEqualTo(7);
        }
    }

    @Test
    void shouldCompleteEveryInterruptedStep() throws Exception {

        AtomicInteger statements = new AtomicInteger();
        ManagedObjects counted = provisionedWithLogin();
        new PostgresManagedServer(container.provisioner(), platform) {
            @Override
            void execute(Connection connection, String sql)
                    throws SQLException {
                statements.incrementAndGet();
                super.execute(connection, sql);
            }
        }.delete(counted);

        assertThat(statements).hasValue(STATEMENTS);
        assertRemoved(counted);

        for (int step = 1; step <= STATEMENTS; step++) {

            ManagedObjects objects = provisionedWithLogin();
            int failAt = step;
            AtomicInteger executed = new AtomicInteger();

            ManagedServerException failure = catchThrowableOfType(
                    ManagedServerException.class,
                    () -> new PostgresManagedServer(
                            container.provisioner(),
                            platform
                    ) {
                        @Override
                        void execute(Connection connection, String sql)
                                throws SQLException {
                            if (executed.incrementAndGet() == failAt) {
                                throw new SQLException("injected", "08006");
                            }
                            super.execute(connection, sql);
                        }
                    }.delete(objects)
            );

            assertThat(failure.getReason())
                    .as("step %d", step)
                    .isEqualTo(Reason.SERVER_UNAVAILABLE);

            server().delete(objects);
            assertRemoved(objects);
        }
    }

    @Test
    void shouldRemoveWhatAnInterruptedProvisioningLeft() throws Exception {

        for (int step = 1; step <= PROVISIONING_STATEMENTS; step++) {

            ManagedObjects objects = newObjects();
            int failAt = step;
            AtomicInteger executed = new AtomicInteger();

            catchThrowableOfType(
                    ManagedServerException.class,
                    () -> new PostgresManagedServer(
                            container.provisioner(),
                            platform
                    ) {
                        @Override
                        void execute(Connection connection, String sql)
                                throws SQLException {
                            if (executed.incrementAndGet() == failAt) {
                                throw new SQLException("injected", "08006");
                            }
                            super.execute(connection, sql);
                        }
                    }.provision(objects)
            );

            server().delete(objects);
            assertRemoved(objects);
        }
    }

    @Test
    void shouldNotTouchObjectsItDidNotCreate() throws Exception {

        ManagedObjects unmarked = newObjects();
        ManagedObjects relabelled = provisioned();
        String password = SECRETS.generateSecret();
        server().issueCredentials(relabelled, password.toCharArray());

        try (Connection admin = container.superuser("postgres");
                Statement statement = admin.createStatement()) {

            statement.execute("CREATE ROLE " + unmarked.quotedRole());
            assertReason(unmarked, Reason.UNEXPECTED_OBJECT);
            assertThat(roleExists(admin, unmarked)).isTrue();
            statement.execute("DROP ROLE " + unmarked.quotedRole());

            // The database was given to something else: neither it
            // nor its role is changed, the login keeps working.
            statement.execute("COMMENT ON DATABASE "
                    + relabelled.quotedDatabase() + " IS 'other'");
            assertReason(relabelled, Reason.UNEXPECTED_OBJECT);
        }

        try (Connection tenant = login(relabelled, password)) {
            assertThat(single(tenant, "SELECT current_database()"))
                    .isEqualTo(relabelled.databaseName());
        }
    }

    @Test
    void shouldWaitForAnotherOperation() throws Exception {

        ManagedObjects objects = provisioned();

        try (Connection other = container.connect(
                "postgres",
                ManagedPostgresContainer.PROVISIONER,
                container.provisionerPassword()
        ); PreparedStatement lock = other.prepareStatement(
                "SELECT pg_advisory_lock(?)"
        )) {
            lock.setLong(1, objects.lockKey());
            lock.executeQuery().close();

            assertReason(objects, Reason.OPERATION_BUSY);
        }

        try (Connection admin = container.superuser("postgres")) {
            assertThat(roleExists(admin, objects)).isTrue();
            assertThat(databaseExists(admin, objects)).isTrue();
        }

        server().delete(objects);
        assertRemoved(objects);
    }

    @Test
    void shouldRefuseThePlatformServerAndASuperuser() throws Exception {

        ManagedObjects objects = provisioned();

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

        for (PostgresManagedServer refused : new PostgresManagedServer[] {
                sameServer, superuser
        }) {
            Reason expected = refused == sameServer
                    ? Reason.PLATFORM_SERVER
                    : Reason.ROLE_NOT_RESTRICTED;

            assertReason(() -> refused.delete(objects), expected);
            assertReason(refused::inventory, expected);
        }

        try (Connection admin = container.superuser("postgres")) {
            assertThat(roleExists(admin, objects)).isTrue();
            assertThat(databaseExists(admin, objects)).isTrue();
        }
    }

    @Test
    void shouldListOnlyObjectsWithGeneratedNames() throws Exception {

        ManagedObjects provisioned = provisioned();
        ManagedObjects unmarked = newObjects();

        try (Connection admin = container.superuser("postgres");
                Statement statement = admin.createStatement()) {

            statement.execute("CREATE ROLE " + unmarked.quotedRole());

            ManagedInventory inventory = server().inventory();

            assertThat(inventory.roles())
                    .containsEntry(provisioned.roleName(), provisioned.marker())
                    .containsEntry(unmarked.roleName(), null)
                    .doesNotContainKeys(
                            "postgres",
                            ManagedPostgresContainer.PROVISIONER
                    );
            assertThat(inventory.databases())
                    .containsEntry(
                            provisioned.databaseName(),
                            provisioned.marker()
                    )
                    .doesNotContainKeys("postgres", "template1");

            statement.execute("DROP ROLE " + unmarked.quotedRole());
        }
    }

    // ========================================================
    // Helpers
    // ========================================================

    private PostgresManagedServer server() {
        return new PostgresManagedServer(container.provisioner(), platform);
    }

    private ManagedObjects provisioned() {
        ManagedObjects objects = newObjects();
        server().provision(objects);
        return objects;
    }

    private ManagedObjects provisionedWithLogin() {
        ManagedObjects objects = provisioned();
        server().issueCredentials(
                objects,
                SECRETS.generateSecret().toCharArray()
        );
        return objects;
    }

    private static ManagedObjects newObjects() {
        UUID id = UUID.randomUUID();
        String suffix = id.toString().replace("-", "");
        return new ManagedObjects(id, "cfdb_" + suffix, "cfrole_" + suffix);
    }

    private static Connection login(ManagedObjects objects, String password)
            throws SQLException {
        return container.connect(
                objects.databaseName(),
                objects.roleName(),
                password
        );
    }

    private void assertReason(ManagedObjects objects, Reason reason) {
        assertReason(() -> server().delete(objects), reason);
    }

    private static void assertReason(Runnable action, Reason reason) {
        ManagedServerException failure = catchThrowableOfType(
                ManagedServerException.class,
                action::run
        );
        assertThat(failure).as("expected %s", reason).isNotNull();
        assertThat(failure.getReason()).isEqualTo(reason);
    }

    private static void assertRemoved(ManagedObjects objects)
            throws SQLException {
        try (Connection admin = container.superuser("postgres")) {
            assertThat(roleExists(admin, objects)).isFalse();
            assertThat(databaseExists(admin, objects)).isFalse();
        }
    }

    private static boolean roleExists(Connection admin, ManagedObjects objects)
            throws SQLException {
        return (Long) single(admin,
                "SELECT COUNT(*) FROM pg_roles WHERE rolname = ?",
                objects.roleName()) == 1L;
    }

    private static boolean databaseExists(
            Connection admin,
            ManagedObjects objects
    ) throws SQLException {
        return (Long) single(admin,
                "SELECT COUNT(*) FROM pg_database WHERE datname = ?",
                objects.databaseName()) == 1L;
    }

    private static Object single(
            Connection connection,
            String sql,
            String... parameters
    ) throws SQLException {
        try (PreparedStatement query = connection.prepareStatement(sql)) {
            for (int index = 0; index < parameters.length; index++) {
                query.setString(index + 1, parameters[index]);
            }
            try (ResultSet result = query.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getObject(1);
            }
        }
    }
}
