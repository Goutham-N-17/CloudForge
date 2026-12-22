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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/**
 * Credentials on a real managed server, which this test starts and
 * removes. Run by scripts/verify-managed-databases.sh.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("test")
@EnabledIfSystemProperty(
        named = "cloudforge.managed-postgres.enabled",
        matches = "true"
)
class PostgresManagedServerCredentialsIntegrationTest {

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
    void shouldLetTheRoleReachOnlyItsOwnDatabase() throws Exception {

        ManagedObjects own = provisioned();
        ManagedObjects other = provisioned();
        String password = SECRETS.generateSecret();

        // No login before credentials are issued: the role has no
        // password, so authentication fails first.
        assertLoginRefused(own, password, "28P01");

        server().issueCredentials(own, password.toCharArray());

        try (Connection tenant = login(own, password);
                Statement statement = tenant.createStatement()) {

            statement.execute("CREATE TABLE orders (id integer)");
            statement.execute("INSERT INTO orders VALUES (1)");
            assertThat(single(tenant, "SELECT current_user"))
                    .isEqualTo(own.roleName());

            assertRefused(statement, "CREATE ROLE intruder");
            assertRefused(statement, "CREATE DATABASE intruder");
            assertRefused(statement, "ALTER ROLE " + own.quotedRole()
                    + " CREATEROLE");
            assertRefused(statement, "SET ROLE "
                    + ManagedPostgresContainer.PROVISIONER);

            // A session of the provisioning role to aim at.
            try (Connection ignored = provisionerConnection()) {
                assertRefused(statement, "SELECT pg_terminate_backend(pid)"
                        + " FROM pg_stat_activity WHERE usename = '"
                        + ManagedPostgresContainer.PROVISIONER + "'");
            }
        }

        for (String database : List.of(
                other.databaseName(),
                "postgres",
                "template1"
        )) {
            SQLException refusal = catchThrowableOfType(
                    SQLException.class,
                    () -> container.connect(
                            database,
                            own.roleName(),
                            password
                    ).close()
            );
            assertThat(refusal.getSQLState()).as(database)
                    .isEqualTo("42501");
        }

        // The password of one role is no password of another.
        assertLoginRefused(other, password, "28P01");

        try (Connection admin = container.superuser("postgres")) {
            assertThat(single(admin, """
                    SELECT rolcanlogin AND NOT rolsuper AND NOT rolcreatedb
                           AND NOT rolcreaterole AND NOT rolreplication
                           AND NOT rolbypassrls AND rolconnlimit = 20
                           AND rolpassword LIKE 'SCRAM-SHA-256$4096:%'
                    FROM pg_authid WHERE rolname = ?
                    """, own.roleName())).isEqualTo(true);
        }
    }

    @Test
    void shouldReplaceThePasswordAndEndItsSessions() throws Exception {

        ManagedObjects objects = provisioned();
        String first = SECRETS.generateSecret();
        String second = SECRETS.generateSecret();

        server().issueCredentials(objects, first.toCharArray());

        try (Connection old = login(objects, first);
                Statement statement = old.createStatement()) {

            statement.execute("SELECT 1");

            server().issueCredentials(objects, second.toCharArray());

            SQLException ended = catchThrowableOfType(
                    SQLException.class,
                    () -> statement.execute("SELECT 1")
            );
            assertThat((Throwable) ended).isNotNull();
        }

        assertLoginRefused(objects, first, "28P01");

        try (Connection current = login(objects, second)) {
            assertThat(single(current, "SELECT current_database()"))
                    .isEqualTo(objects.databaseName());
        }
    }

    @Test
    void shouldKeepPasswordsOutOfTheServerLog() throws Exception {

        ManagedObjects objects = provisioned();
        String password = SECRETS.generateSecret();

        server().issueCredentials(objects, password.toCharArray());

        String logs = container.logs();

        // Statements were logged, the init script's included. JDBC
        // statements are logged as "execute <unnamed>: ...".
        assertThat(logs)
                .contains(": ALTER ROLE " + objects.quotedRole()
                        + " WITH LOGIN PASSWORD 'SCRAM-SHA-256$4096:")
                .contains("statement: REVOKE ALL ON DATABASE postgres"
                        + " FROM PUBLIC")
                .doesNotContain(password)
                .doesNotContain(container.provisionerPassword());
    }

    @Test
    void shouldNotTouchARoleItDidNotCreate() throws Exception {

        ManagedObjects unmarked = newObjects();
        ManagedObjects member = provisioned();
        String foreignPassword = SECRETS.generateSecret();

        try (Connection admin = container.superuser("postgres");
                Statement statement = admin.createStatement()) {

            statement.execute("CREATE ROLE " + unmarked.quotedRole()
                    + " LOGIN PASSWORD '" + foreignPassword + "'");
            String before = password(admin, unmarked);

            assertReason(unmarked, Reason.UNEXPECTED_OBJECT);
            assertThat(password(admin, unmarked)).isEqualTo(before);

            // A role of CloudForge that was given more rights.
            statement.execute("GRANT pg_read_all_data TO "
                    + member.quotedRole());

            assertReason(member, Reason.UNEXPECTED_OBJECT);
            assertCannotLogIn(admin, member);

            statement.execute("DROP ROLE " + unmarked.quotedRole());
        }
    }

    @Test
    void shouldReportObjectsThatNoLongerExist() throws Exception {

        assertReason(newObjects(), Reason.OBJECT_MISSING);

        ManagedObjects objects = provisioned();

        try (Connection admin = container.superuser("postgres");
                Statement statement = admin.createStatement()) {

            statement.execute("DROP DATABASE " + objects.quotedDatabase());

            assertReason(objects, Reason.OBJECT_MISSING);
            assertCannotLogIn(admin, objects);
        }
    }

    @Test
    void shouldRefuseADatabaseThatIsNoLongerIsolated() throws Exception {

        ManagedObjects objects = provisioned();

        try (Connection admin = container.superuser("postgres");
                Statement statement = admin.createStatement()) {

            statement.execute("GRANT CONNECT ON DATABASE "
                    + objects.quotedDatabase() + " TO PUBLIC");

            assertReason(objects, Reason.SERVER_ERROR);
            assertCannotLogIn(admin, objects);
        }
    }

    @Test
    void shouldWaitForAnotherOperation() throws Exception {

        ManagedObjects objects = provisioned();

        try (Connection other = provisionerConnection();
                PreparedStatement lock = other.prepareStatement(
                        "SELECT pg_advisory_lock(?)"
                )) {
            lock.setLong(1, objects.lockKey());
            lock.executeQuery().close();

            assertReason(objects, Reason.OPERATION_BUSY);
        }

        try (Connection admin = container.superuser("postgres")) {
            assertCannotLogIn(admin, objects);
        }
    }

    @Test
    void shouldRefuseThePlatformServerAndASuperuser() throws Exception {

        ManagedObjects objects = provisioned();
        char[] password = SECRETS.generateSecret().toCharArray();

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

        assertReason(sameServer, objects, password, Reason.PLATFORM_SERVER);
        assertReason(superuser, objects, password, Reason.ROLE_NOT_RESTRICTED);

        try (Connection admin = container.superuser("postgres")) {
            assertCannotLogIn(admin, objects);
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

    private static Connection provisionerConnection() throws SQLException {
        return container.connect(
                "postgres",
                ManagedPostgresContainer.PROVISIONER,
                container.provisionerPassword()
        );
    }

    private void assertReason(ManagedObjects objects, Reason reason) {
        assertReason(
                server(),
                objects,
                SECRETS.generateSecret().toCharArray(),
                reason
        );
    }

    private static void assertReason(
            PostgresManagedServer server,
            ManagedObjects objects,
            char[] password,
            Reason reason
    ) {
        ManagedServerException failure = catchThrowableOfType(
                ManagedServerException.class,
                () -> server.issueCredentials(objects, password)
        );
        assertThat(failure).as("expected %s", reason).isNotNull();
        assertThat(failure.getReason()).isEqualTo(reason);
    }

    private static void assertLoginRefused(
            ManagedObjects objects,
            String password,
            String sqlState
    ) {
        SQLException refusal = catchThrowableOfType(
                SQLException.class,
                () -> login(objects, password).close()
        );
        assertThat((Throwable) refusal).isNotNull();
        assertThat(refusal.getSQLState()).isEqualTo(sqlState);
    }

    private static void assertCannotLogIn(
            Connection admin,
            ManagedObjects objects
    ) throws SQLException {
        assertThat(single(admin, """
                SELECT NOT rolcanlogin AND rolpassword IS NULL
                FROM pg_authid WHERE rolname = ?
                """, objects.roleName())).isEqualTo(true);
    }

    private static void assertRefused(Statement statement, String sql) {
        SQLException refusal = catchThrowableOfType(
                SQLException.class,
                () -> statement.execute(sql)
        );
        assertThat((Throwable) refusal).as(sql).isNotNull();
        assertThat(refusal.getSQLState()).as(sql).isEqualTo("42501");
    }

    private static String password(Connection admin, ManagedObjects objects)
            throws SQLException {
        return (String) single(admin,
                "SELECT rolpassword FROM pg_authid WHERE rolname = ?",
                objects.roleName());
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
