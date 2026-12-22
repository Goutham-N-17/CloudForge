package com.cloudforge.controlplane.provisioning.server;

import com.cloudforge.controlplane.config.ProvisioningProperties;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException.Reason;

import org.postgresql.util.PasswordUtil;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Creates roles and databases on the managed PostgreSQL instance.
 *
 * CREATE DATABASE cannot run in a transaction, so each step looks
 * at what exists first. The provisioning role owns every database;
 * the role of the project only receives privileges on it.
 *
 * Passwords of roles are hashed here. Only their SCRAM-SHA-256
 * verifier reaches the server.
 */
@Component
public class PostgresManagedServer implements ManagedServer {

    private static final String CONNECT_TIMEOUT_SECONDS = "5";

    /** Longer than a statement may take. */
    private static final String SOCKET_TIMEOUT_SECONDS = "40";

    private static final String SESSION_LIMITS =
            "-c statement_timeout=30000 -c lock_timeout=10000";

    private static final int MAX_CONNECTIONS = 20;

    /** How long ending one session may take. */
    private static final int SESSION_END_MILLIS = 5000;

    /** SCRAM-SHA-256$iterations:salt$storedKey:serverKey */
    private static final Pattern SCRAM_VERIFIER = Pattern.compile(
            "SCRAM-SHA-256\\$[0-9]+:[A-Za-z0-9+/]+={0,2}"
                    + "\\$[A-Za-z0-9+/]+={0,2}:[A-Za-z0-9+/]+={0,2}"
    );

    private final ProvisioningProperties.Server settings;

    private final JdbcTemplate platform;

    public PostgresManagedServer(
            ProvisioningProperties properties,
            JdbcTemplate platform
    ) {
        this.settings = properties.server();
        this.platform = platform;
    }

    @Override
    public void verify() {
        try (Connection connection = connect(settings.database())) {
            requireRestrictedForeignServer(connection);
        } catch (SQLException exception) {
            throw translate(exception);
        }
    }

    @Override
    public void provision(ManagedObjects objects) {

        try (Connection administration = connect(settings.database())) {

            requireRestrictedForeignServer(administration);
            lock(administration, objects);

            createRole(administration, objects);
            createDatabase(administration, objects);

            try (Connection inside = connect(objects.databaseName())) {
                execute(inside, "REVOKE ALL ON SCHEMA public"
                        + " FROM PUBLIC");
                execute(inside, "GRANT USAGE, CREATE ON SCHEMA public"
                        + " TO " + objects.quotedRole());
            }

            execute(administration, "GRANT CONNECT, TEMPORARY"
                    + " ON DATABASE " + objects.quotedDatabase()
                    + " TO " + objects.quotedRole());

            requireIsolation(administration, objects);

        } catch (SQLException exception) {
            throw translate(exception);
        }
    }

    @Override
    public void issueCredentials(
            ManagedObjects objects,
            char[] password
    ) {
        String verifier = verifier(password);

        try (Connection administration = connect(settings.database())) {

            requireRestrictedForeignServer(administration);
            lock(administration, objects);
            requireProvisioned(administration, objects);

            execute(administration, "ALTER ROLE " + objects.quotedRole()
                    + " WITH LOGIN PASSWORD '" + verifier + "'");

            endSessions(administration, objects);

        } catch (SQLException exception) {
            throw translate(exception);
        }
    }

    @Override
    public void delete(ManagedObjects objects) {

        try (Connection administration = connect(settings.database())) {

            requireRestrictedForeignServer(administration);
            lock(administration, objects);

            // Both are checked before anything changes.
            boolean role = markedRoleExists(administration, objects);
            boolean database = databaseExists(administration, objects);

            if (role) {
                execute(administration, "ALTER ROLE " + objects.quotedRole()
                        + " NOLOGIN PASSWORD NULL");
                endSessions(administration, objects);
            }

            if (database) {
                execute(administration, "ALTER DATABASE "
                        + objects.quotedDatabase()
                        + " WITH ALLOW_CONNECTIONS false");
                execute(administration, "DROP DATABASE "
                        + objects.quotedDatabase() + " WITH (FORCE)");
            }

            if (role) {
                execute(administration, "DROP ROLE " + objects.quotedRole());
            }

            requireRemoved(administration, objects);

        } catch (SQLException exception) {
            throw translate(exception);
        }
    }

    @Override
    public ManagedInventory inventory() {

        try (Connection administration = connect(settings.database())) {

            requireRestrictedForeignServer(administration);

            return new ManagedInventory(
                    comments(administration, """
                            SELECT rolname,
                                   shobj_description(oid, 'pg_authid')
                            FROM pg_roles
                            WHERE rolname ~ '^cfrole_[0-9a-f]{32}$'
                            """),
                    comments(administration, """
                            SELECT datname,
                                   shobj_description(oid, 'pg_database')
                            FROM pg_database
                            WHERE datname ~ '^cfdb_[0-9a-f]{32}$'
                            """)
            );

        } catch (SQLException exception) {
            throw translate(exception);
        }
    }

    @Override
    public Map<String, Long> databaseSizes() {

        try (Connection administration = connect(settings.database())) {

            requireRestrictedForeignServer(administration);

            Map<String, Long> sizes = new HashMap<>();

            // Only a database whose marker names it: the identifier
            // in the marker, without dashes, is the generated name.
            try (Statement statement = administration.createStatement();
                    ResultSet rows = statement.executeQuery("""
                            SELECT datname, pg_database_size(oid)
                            FROM pg_database
                            WHERE datname ~ '^cfdb_[0-9a-f]{32}$'
                              AND datallowconn
                              AND has_database_privilege(oid, 'CONNECT')
                              AND shobj_description(oid, 'pg_database')
                                  = 'cloudforge:managed-database:'
                                    || regexp_replace(
                                        substr(datname, 6),
                                        '^(.{8})(.{4})(.{4})(.{4})(.{12})$',
                                        '\\1-\\2-\\3-\\4-\\5'
                                    )
                            """)) {
                while (rows.next()) {
                    sizes.put(rows.getString(1), rows.getLong(2));
                }
            }

            return sizes;

        } catch (SQLException exception) {
            throw translate(exception);
        }
    }

    /**
     * Hashes a password with a random salt, as PostgreSQL itself
     * does, so that the server and its logs never see it.
     */
    static String verifier(char[] password) {

        if (password.length == 0) {
            throw new IllegalArgumentException(
                    "A password cannot be empty"
            );
        }

        // The library may clear the array it is given.
        String verifier = PasswordUtil.encodeScramSha256(
                password.clone()
        );

        // Placed inside a quoted literal, so it must not contain
        // anything but the characters of its format.
        if (!SCRAM_VERIFIER.matcher(verifier).matches()) {
            throw new IllegalStateException(
                    "The password verifier has an unexpected form"
            );
        }

        return verifier;
    }

    // ========================================================
    // Steps
    // ========================================================

    private void createRole(
            Connection connection,
            ManagedObjects objects
    ) throws SQLException {

        if (roleExists(connection, objects)) {
            return;
        }

        // One transaction, so no role exists without its marker.
        connection.setAutoCommit(false);

        try {
            execute(connection, "CREATE ROLE " + objects.quotedRole()
                    + " NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE"
                    + " NOREPLICATION NOBYPASSRLS"
                    + " CONNECTION LIMIT " + MAX_CONNECTIONS);
            execute(connection, "COMMENT ON ROLE "
                    + objects.quotedRole()
                    + " IS '" + objects.marker() + "'");
            connection.commit();
        } catch (SQLException exception) {
            connection.rollback();
            throw exception;
        } finally {
            connection.setAutoCommit(true);
        }
    }

    /**
     * Whether the role exists. A role without the marker, with an
     * attribute beyond LOGIN or with the membership of another role
     * was not created for this database and is never changed.
     */
    private static boolean roleExists(
            Connection connection,
            ManagedObjects objects
    ) throws SQLException {

        try (PreparedStatement query = connection.prepareStatement("""
                SELECT rolsuper OR rolcreaterole OR rolcreatedb
                           OR rolreplication OR rolbypassrls
                           OR EXISTS (
                               SELECT 1
                               FROM pg_auth_members
                               WHERE member = pg_roles.oid
                           ),
                       shobj_description(oid, 'pg_authid')
                FROM pg_roles
                WHERE rolname = ?
                """)) {

            query.setString(1, objects.roleName());

            try (ResultSet role = query.executeQuery()) {

                if (!role.next()) {
                    return false;
                }

                if (role.getBoolean(1)
                        || !objects.marker().equals(role.getString(2))) {
                    throw new ManagedServerException(
                            Reason.UNEXPECTED_OBJECT
                    );
                }

                return true;
            }
        }
    }

    /**
     * Whether the role exists. Only its marker is required: a role
     * of this managed database that was given more rights is still
     * removed by a deletion.
     */
    private static boolean markedRoleExists(
            Connection connection,
            ManagedObjects objects
    ) throws SQLException {

        try (PreparedStatement query = connection.prepareStatement("""
                SELECT shobj_description(oid, 'pg_authid')
                FROM pg_roles
                WHERE rolname = ?
                """)) {

            query.setString(1, objects.roleName());

            try (ResultSet role = query.executeQuery()) {

                if (!role.next()) {
                    return false;
                }

                if (!objects.marker().equals(role.getString(1))) {
                    throw new ManagedServerException(
                            Reason.UNEXPECTED_OBJECT
                    );
                }

                return true;
            }
        }
    }

    /** Checks the result of a deletion instead of trusting it. */
    private static void requireRemoved(
            Connection connection,
            ManagedObjects objects
    ) throws SQLException {

        try (PreparedStatement query = connection.prepareStatement("""
                SELECT NOT EXISTS (
                           SELECT 1 FROM pg_roles WHERE rolname = ?
                       )
                       AND NOT EXISTS (
                           SELECT 1 FROM pg_database WHERE datname = ?
                       )
                """)) {

            query.setString(1, objects.roleName());
            query.setString(2, objects.databaseName());

            if (!isTrue(query)) {
                throw new ManagedServerException(Reason.SERVER_ERROR);
            }
        }
    }

    private static Map<String, String> comments(
            Connection connection,
            String sql
    ) throws SQLException {

        Map<String, String> found = new HashMap<>();

        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                found.put(rows.getString(1), rows.getString(2));
            }
        }

        return found;
    }

    /**
     * Requires the role and the database of a ready managed
     * database, still isolated as provisioning left them.
     */
    private static void requireProvisioned(
            Connection connection,
            ManagedObjects objects
    ) throws SQLException {

        if (!roleExists(connection, objects)
                || !databaseExists(connection, objects)) {
            throw new ManagedServerException(Reason.OBJECT_MISSING);
        }

        requireIsolation(connection, objects);
    }

    /**
     * Ends the sessions of the role. They logged in with an earlier
     * password; the new one has not been returned yet, so no session
     * may remain.
     */
    private static void endSessions(
            Connection connection,
            ManagedObjects objects
    ) throws SQLException {

        try (PreparedStatement end = connection.prepareStatement("""
                SELECT count(pg_terminate_backend(pid, ?))
                FROM pg_stat_activity
                WHERE usename = ?
                """)) {
            end.setLong(1, SESSION_END_MILLIS);
            end.setString(2, objects.roleName());
            end.executeQuery().close();
        }

        try (PreparedStatement left = connection.prepareStatement("""
                SELECT NOT EXISTS (
                    SELECT 1
                    FROM pg_stat_activity
                    WHERE usename = ?
                )
                """)) {
            left.setString(1, objects.roleName());

            if (!isTrue(left)) {
                throw new ManagedServerException(Reason.SERVER_ERROR);
            }
        }
    }

    /**
     * Creates the database closed for connections and opens it
     * after the access of PUBLIC was removed.
     *
     * A database that is still closed, belongs to this role and has
     * no comment is a creation that was interrupted.
     */
    private void createDatabase(
            Connection connection,
            ManagedObjects objects
    ) throws SQLException {

        String name = objects.quotedDatabase();

        if (!databaseExists(connection, objects)) {
            execute(connection, "CREATE DATABASE " + name
                    + " TEMPLATE template0 ENCODING 'UTF8'"
                    + " ALLOW_CONNECTIONS false"
                    + " CONNECTION LIMIT " + MAX_CONNECTIONS);
        }

        execute(connection, "COMMENT ON DATABASE " + name
                + " IS '" + objects.marker() + "'");
        execute(connection, "REVOKE ALL ON DATABASE " + name
                + " FROM PUBLIC");
        execute(connection, "ALTER DATABASE " + name
                + " WITH ALLOW_CONNECTIONS true");
    }

    private static boolean databaseExists(
            Connection connection,
            ManagedObjects objects
    ) throws SQLException {

        try (PreparedStatement query = connection.prepareStatement("""
                SELECT pg_get_userbyid(datdba) = current_user,
                       datallowconn,
                       shobj_description(oid, 'pg_database')
                FROM pg_database
                WHERE datname = ?
                """)) {

            query.setString(1, objects.databaseName());

            try (ResultSet database = query.executeQuery()) {

                if (!database.next()) {
                    return false;
                }

                boolean owned = database.getBoolean(1);
                boolean open = database.getBoolean(2);
                String comment = database.getString(3);

                if (!owned || (comment == null
                        ? open
                        : !comment.equals(objects.marker()))) {
                    throw new ManagedServerException(
                            Reason.UNEXPECTED_OBJECT
                    );
                }

                return true;
            }
        }
    }

    /** Checks the result instead of trusting the statements. */
    private static void requireIsolation(
            Connection connection,
            ManagedObjects objects
    ) throws SQLException {

        try (PreparedStatement query = connection.prepareStatement("""
                SELECT datallowconn
                       AND has_database_privilege(?, oid, 'CONNECT')
                       AND NOT has_database_privilege(?, oid, 'CREATE')
                       AND datacl IS NOT NULL
                       AND NOT EXISTS (
                           SELECT 1
                           FROM aclexplode(datacl)
                           WHERE grantee = 0
                       )
                FROM pg_database
                WHERE datname = ?
                """)) {

            query.setString(1, objects.roleName());
            query.setString(2, objects.roleName());
            query.setString(3, objects.databaseName());

            if (!isTrue(query)) {
                throw new ManagedServerException(Reason.SERVER_ERROR);
            }
        }
    }

    // ========================================================
    // Connections
    // ========================================================

    private Connection connect(String database) throws SQLException {

        Properties properties = new Properties();
        properties.setProperty("user", settings.username());
        properties.setProperty("password", settings.password());
        properties.setProperty("connectTimeout", CONNECT_TIMEOUT_SECONDS);
        properties.setProperty("loginTimeout", CONNECT_TIMEOUT_SECONDS);
        properties.setProperty("socketTimeout", SOCKET_TIMEOUT_SECONDS);
        properties.setProperty("options", SESSION_LIMITS);
        properties.setProperty(
                "ApplicationName",
                "cloudforge-provisioning"
        );

        return DriverManager.getConnection(
                "jdbc:postgresql://" + settings.host() + ":"
                        + settings.port() + "/" + database,
                properties
        );
    }

    /** Runs before every change, in the session that makes it. */
    private void requireRestrictedForeignServer(Connection connection)
            throws SQLException {

        Long platformServer = platform.queryForObject(
                "SELECT system_identifier FROM pg_control_system()",
                Long.class
        );

        try (Statement statement = connection.createStatement();
                ResultSet server = statement.executeQuery("""
                        SELECT (SELECT system_identifier
                                FROM pg_control_system()),
                               rolsuper
                        FROM pg_roles
                        WHERE rolname = current_user
                        """)) {

            server.next();

            if (platformServer == null
                    || platformServer == server.getLong(1)) {
                throw new ManagedServerException(
                        Reason.PLATFORM_SERVER
                );
            }

            if (server.getBoolean(2)) {
                throw new ManagedServerException(
                        Reason.ROLE_NOT_RESTRICTED
                );
            }
        }
    }

    /**
     * Keeps an attempt that lost its ownership from working beside
     * its successor. The lock ends with the session.
     */
    private static void lock(
            Connection connection,
            ManagedObjects objects
    ) throws SQLException {

        try (PreparedStatement query = connection.prepareStatement(
                "SELECT pg_try_advisory_lock(?)"
        )) {
            query.setLong(1, objects.lockKey());

            if (!isTrue(query)) {
                throw new ManagedServerException(Reason.OPERATION_BUSY);
            }
        }
    }

    /** Runs a statement whose names were generated. */
    void execute(Connection connection, String sql)
            throws SQLException {

        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private static boolean isTrue(PreparedStatement query)
            throws SQLException {

        try (ResultSet result = query.executeQuery()) {
            return result.next() && result.getBoolean(1);
        }
    }

    private static ManagedServerException translate(
            SQLException exception
    ) {
        String state = exception.getSQLState();

        // Connection failures, a refused login, no free connection
        // and a server that is starting or stopping.
        boolean unavailable = state == null
                || state.startsWith("08")
                || state.startsWith("28")
                || state.startsWith("57P")
                || state.equals("53300");

        return new ManagedServerException(
                unavailable
                        ? Reason.SERVER_UNAVAILABLE
                        : Reason.SERVER_ERROR,
                state
        );
    }
}
