package com.cloudforge.controlplane.provisioning.server;

import com.cloudforge.controlplane.config.ProvisioningProperties;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException.Reason;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;

import java.net.ServerSocket;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Provisioning on a real managed server, which this test starts
 * and removes. Run by scripts/verify-managed-databases.sh.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@EnabledIfSystemProperty(
        named = "cloudforge.managed-postgres.enabled",
        matches = "true"
)
class PostgresManagedServerIntegrationTest {

    /** Statements of a complete provisioning. */
    private static final int STATEMENTS = 9;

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
    void shouldSetUpARestrictedProvisioner() throws Exception {

        try (Connection admin = container.superuser("postgres")) {

            assertThat(single(admin, """
                    SELECT NOT rolsuper AND rolcreatedb AND rolcreaterole
                           AND NOT rolreplication AND NOT rolbypassrls
                           AND rolcanlogin
                    FROM pg_roles WHERE rolname = ?
                    """, ManagedPostgresContainer.PROVISIONER)).isEqualTo(true);

            assertThat(single(admin, """
                    SELECT pg_has_role(?, 'pg_signal_backend', 'MEMBER')
                    """, ManagedPostgresContainer.PROVISIONER)).isEqualTo(true);

            for (String database : List.of("postgres", "template1")) {
                assertThat(single(admin, """
                        SELECT EXISTS (
                            SELECT 1
                            FROM pg_database, aclexplode(datacl)
                            WHERE datname = ? AND grantee = 0
                        )
                        """, database)).isEqualTo(false);
            }
        }
    }

    @Test
    void shouldCreateAnIsolatedDatabase() throws Exception {

        ManagedObjects first = newObjects();
        ManagedObjects second = newObjects();

        server().provision(first);
        server().provision(second);

        assertProvisioned(first);
        assertProvisioned(second);

        String password = UUID.randomUUID().toString();

        // Done by the credential step, which comes later.
        try (Connection admin = container.superuser("postgres");
                Statement statement = admin.createStatement()) {
            statement.execute("ALTER ROLE " + first.quotedRole()
                    + " LOGIN PASSWORD '" + password + "'");
        }

        try (Connection tenant = container.connect(
                first.databaseName(),
                first.roleName(),
                password
        ); Statement statement = tenant.createStatement()) {

            statement.execute("CREATE TABLE orders (id integer)");
            statement.execute("INSERT INTO orders VALUES (1)");
            statement.execute("CREATE TEMPORARY TABLE scratch (id integer)");

            assertRefused(statement, "CREATE ROLE intruder");
            assertRefused(statement, "CREATE DATABASE intruder");
            assertRefused(statement, "CREATE SCHEMA intruder");
            assertRefused(statement, "ALTER ROLE " + first.quotedRole()
                    + " CREATEDB");
            assertRefused(statement, "DROP DATABASE "
                    + second.quotedDatabase());
            assertRefused(statement, "SET ROLE "
                    + ManagedPostgresContainer.PROVISIONER);
        }

        for (String database : List.of(
                second.databaseName(),
                "postgres",
                "template1"
        )) {
            SQLException refusal = catchThrowableOfType(
                    SQLException.class,
                    () -> container.connect(
                            database,
                            first.roleName(),
                            password
                    ).close()
            );
            assertThat(refusal.getSQLState()).isEqualTo("42501");
        }

        // The provisioning role cannot read what projects store.
        try (Connection owner = connectAsProvisioner(first.databaseName());
                Statement statement = owner.createStatement()) {
            assertRefused(statement, "SELECT * FROM orders");
        }

        // The other role was never given a login.
        try (Connection admin = container.superuser("postgres")) {
            assertThat(single(admin,
                    "SELECT rolcanlogin FROM pg_roles WHERE rolname = ?",
                    second.roleName())).isEqualTo(false);
        }
    }

    @Test
    void shouldRepeatWithoutChange() throws Exception {

        ManagedObjects objects = newObjects();

        server().provision(objects);
        server().provision(objects);
        server().provision(objects);

        assertProvisioned(objects);
    }

    @Test
    void shouldCompleteEveryInterruptedStep() throws Exception {

        AtomicInteger statements = new AtomicInteger();
        ManagedObjects counted = newObjects();
        new PostgresManagedServer(container.provisioner(), platform) {
            @Override
            void execute(Connection connection, String sql)
                    throws SQLException {
                statements.incrementAndGet();
                super.execute(connection, sql);
            }
        }.provision(counted);

        assertThat(statements).hasValue(STATEMENTS);

        for (int step = 1; step <= STATEMENTS; step++) {

            ManagedObjects objects = newObjects();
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
                    }.provision(objects)
            );

            assertThat(failure.getReason())
                    .as("step %d", step)
                    .isEqualTo(Reason.SERVER_UNAVAILABLE);

            server().provision(objects);
            assertProvisioned(objects);
        }
    }

    @Test
    void shouldNotTouchObjectsItDidNotCreate() throws Exception {

        List<String> cleanup = new ArrayList<>();

        try (Connection admin = container.superuser("postgres");
                Statement statement = admin.createStatement()) {

            // A role without the marker.
            ManagedObjects unmarked = newObjects();
            statement.execute("CREATE ROLE " + unmarked.quotedRole());
            cleanup.add("DROP ROLE " + unmarked.quotedRole());
            assertUnexpected(unmarked);
            assertThat(comment(admin, "pg_roles", "rolname",
                    unmarked.roleName(), "pg_authid")).isNull();
            assertThat(exists(admin, unmarked.databaseName())).isFalse();

            // A role with the marker and a privilege.
            ManagedObjects privileged = newObjects();
            statement.execute("CREATE ROLE " + privileged.quotedRole()
                    + " CREATEDB");
            statement.execute("COMMENT ON ROLE " + privileged.quotedRole()
                    + " IS '" + privileged.marker() + "'");
            cleanup.add("DROP ROLE " + privileged.quotedRole());
            assertUnexpected(privileged);

            // A database of another owner.
            ManagedObjects foreign = newObjects();
            statement.execute("CREATE DATABASE " + foreign.quotedDatabase());
            cleanup.add(0, "DROP DATABASE " + foreign.quotedDatabase());
            cleanup.add("DROP ROLE IF EXISTS " + foreign.quotedRole());
            assertUnexpected(foreign);
            assertThat(comment(admin, "pg_database", "datname",
                    foreign.databaseName(), "pg_database")).isNull();

            // A database with the marker of another managed database.
            ManagedObjects other = newObjects();
            try (Connection owner = connectAsProvisioner("postgres");
                    Statement create = owner.createStatement()) {
                create.execute("CREATE DATABASE " + other.quotedDatabase());
                create.execute("COMMENT ON DATABASE "
                        + other.quotedDatabase() + " IS '"
                        + newObjects().marker() + "'");
            }
            cleanup.add(0, "DROP DATABASE " + other.quotedDatabase());
            cleanup.add("DROP ROLE IF EXISTS " + other.quotedRole());
            assertUnexpected(other);

            // Open for connections, but never marked.
            ManagedObjects open = newObjects();
            try (Connection owner = connectAsProvisioner("postgres");
                    Statement create = owner.createStatement()) {
                create.execute("CREATE DATABASE " + open.quotedDatabase());
            }
            cleanup.add(0, "DROP DATABASE " + open.quotedDatabase());
            cleanup.add("DROP ROLE IF EXISTS " + open.quotedRole());
            assertUnexpected(open);
            assertThat(comment(admin, "pg_database", "datname",
                    open.databaseName(), "pg_database")).isNull();

        } finally {
            try (Connection admin = container.superuser("postgres");
                    Statement statement = admin.createStatement()) {
                for (String sql : cleanup) {
                    statement.execute(sql);
                }
            }
        }
    }

    @Test
    void shouldRefuseThePlatformServer() throws Exception {

        DriverManagerDataSource sameServer = new DriverManagerDataSource(
                "jdbc:postgresql://127.0.0.1:" + container.port()
                        + "/postgres",
                "postgres",
                superuserPassword()
        );

        PostgresManagedServer server = new PostgresManagedServer(
                container.provisioner(),
                new JdbcTemplate(sameServer)
        );
        ManagedObjects objects = newObjects();

        assertReason(server::verify, Reason.PLATFORM_SERVER);
        assertReason(() -> server.provision(objects), Reason.PLATFORM_SERVER);
        assertNothingCreated(objects);
    }

    @Test
    void shouldRefuseASuperuser() throws Exception {

        PostgresManagedServer server = new PostgresManagedServer(
                container.superuser(),
                platform
        );
        ManagedObjects objects = newObjects();

        assertReason(server::verify, Reason.ROLE_NOT_RESTRICTED);
        assertReason(
                () -> server.provision(objects),
                Reason.ROLE_NOT_RESTRICTED
        );
        assertNothingCreated(objects);
    }

    @Test
    void shouldReportAServerThatCannotBeUsed() throws Exception {

        ManagedServerException refused = catchThrowableOfType(
                ManagedServerException.class,
                () -> new PostgresManagedServer(
                        container.settings(
                                ManagedPostgresContainer.PROVISIONER,
                                "wrong-password"
                        ),
                        platform
                ).verify()
        );
        assertThat(refused.getReason()).isEqualTo(Reason.SERVER_UNAVAILABLE);
        assertThat(refused.getMessage()).isEqualTo(
                "SERVER_UNAVAILABLE, SQL state 28P01"
        );

        int unused;
        try (ServerSocket socket = new ServerSocket(0)) {
            unused = socket.getLocalPort();
        }

        ProvisioningProperties nowhere = container.provisioner();
        ProvisioningProperties.Server settings = nowhere.server();

        assertReason(() -> new PostgresManagedServer(
                new ProvisioningProperties(true, 5, 8, 120,
                        new ProvisioningProperties.Server(
                                settings.host(),
                                unused,
                                settings.database(),
                                settings.username(),
                                settings.password()
                        )),
                platform
        ).verify(), Reason.SERVER_UNAVAILABLE);
    }

    @Test
    void shouldWaitForAnotherAttempt() throws Exception {

        ManagedObjects objects = newObjects();

        try (Connection other = connectAsProvisioner("postgres");
                PreparedStatement lock = other.prepareStatement(
                        "SELECT pg_advisory_lock(?)"
                )) {
            lock.setLong(1, objects.lockKey());
            lock.executeQuery().close();

            assertReason(
                    () -> server().provision(objects),
                    Reason.OPERATION_BUSY
            );
            assertNothingCreated(objects);
        }

        server().provision(objects);
        assertProvisioned(objects);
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

    private static void assertProvisioned(ManagedObjects objects)
            throws Exception {

        try (Connection admin = container.superuser("postgres")) {

            assertThat(single(admin, """
                    SELECT NOT rolcanlogin AND NOT rolsuper
                           AND NOT rolcreatedb AND NOT rolcreaterole
                           AND NOT rolreplication AND NOT rolbypassrls
                           AND rolconnlimit = 20
                    FROM pg_roles WHERE rolname = ?
                    """, objects.roleName())).isEqualTo(true);

            assertThat(comment(admin, "pg_roles", "rolname",
                    objects.roleName(), "pg_authid"))
                    .isEqualTo(objects.marker());

            assertThat(single(admin, """
                    SELECT pg_get_userbyid(datdba) = ?
                           AND datallowconn
                           AND datconnlimit = 20
                           AND pg_encoding_to_char(encoding) = 'UTF8'
                           AND NOT EXISTS (
                               SELECT 1 FROM aclexplode(datacl)
                               WHERE grantee = 0
                           )
                    FROM pg_database WHERE datname = ?
                    """, ManagedPostgresContainer.PROVISIONER,
                    objects.databaseName())).isEqualTo(true);

            assertThat(comment(admin, "pg_database", "datname",
                    objects.databaseName(), "pg_database"))
                    .isEqualTo(objects.marker());

            assertThat(single(admin, """
                    SELECT has_database_privilege(?, ?, 'CONNECT')
                           AND has_database_privilege(?, ?, 'TEMPORARY')
                           AND NOT has_database_privilege(?, ?, 'CREATE')
                    """, objects.roleName(), objects.databaseName(),
                    objects.roleName(), objects.databaseName(),
                    objects.roleName(), objects.databaseName()))
                    .isEqualTo(true);
        }

        try (Connection inside = container.superuser(objects.databaseName())) {
            assertThat(single(inside, """
                    SELECT has_schema_privilege(?, 'public', 'USAGE')
                           AND has_schema_privilege(?, 'public', 'CREATE')
                           AND NOT EXISTS (
                               SELECT 1
                               FROM pg_namespace, aclexplode(nspacl)
                               WHERE nspname = 'public' AND grantee = 0
                           )
                    """, objects.roleName(), objects.roleName()))
                    .isEqualTo(true);
        }
    }

    private static void assertNothingCreated(ManagedObjects objects)
            throws Exception {
        try (Connection admin = container.superuser("postgres")) {
            assertThat(exists(admin, objects.databaseName())).isFalse();
            assertThat(single(admin,
                    "SELECT COUNT(*) FROM pg_roles WHERE rolname = ?",
                    objects.roleName())).isEqualTo(0L);
        }
    }

    private void assertUnexpected(ManagedObjects objects) {
        assertReason(
                () -> server().provision(objects),
                Reason.UNEXPECTED_OBJECT
        );
    }

    private static void assertReason(Runnable action, Reason reason) {
        ManagedServerException failure = catchThrowableOfType(
                ManagedServerException.class,
                action::run
        );
        assertThat(failure).as("expected %s", reason).isNotNull();
        assertThat(failure.getReason()).isEqualTo(reason);
    }

    private static void assertRefused(Statement statement, String sql) {
        SQLException refusal = catchThrowableOfType(
                SQLException.class,
                () -> statement.execute(sql)
        );
        assertThat((Throwable) refusal).as(sql).isNotNull();
        assertThat(refusal.getSQLState()).as(sql).isEqualTo("42501");
    }

    private static Connection connectAsProvisioner(String database)
            throws SQLException {
        ProvisioningProperties.Server settings =
                container.provisioner().server();
        return container.connect(
                database,
                settings.username(),
                settings.password()
        );
    }

    private static String superuserPassword() {
        return container.superuser().server().password();
    }

    private static boolean exists(Connection admin, String database)
            throws SQLException {
        return (Long) single(admin,
                "SELECT COUNT(*) FROM pg_database WHERE datname = ?",
                database) == 1L;
    }

    private static String comment(
            Connection admin,
            String catalog,
            String column,
            String name,
            String sharedCatalog
    ) throws SQLException {
        return (String) single(admin,
                "SELECT shobj_description(oid, '" + sharedCatalog + "')"
                        + " FROM " + catalog + " WHERE " + column + " = ?",
                name);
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
