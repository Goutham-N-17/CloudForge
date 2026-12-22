package com.cloudforge.controlplane.provisioning.server;

import com.cloudforge.controlplane.config.ProvisioningProperties;
import com.cloudforge.controlplane.security.SecretGenerator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * A disposable managed PostgreSQL instance, set up by the shipped
 * init script. Its data lives in memory and it is removed on close.
 *
 * Every statement is logged, also during the init script, so tests
 * can show that no password reaches the log of the server.
 */
final class ManagedPostgresContainer implements AutoCloseable {

    static final String PROVISIONER = "cloudforge_provisioner";

    private static final Path INIT_SCRIPT = Path.of(
            "..", "infrastructure", "managed-postgres", "init-provisioner.sh"
    ).toAbsolutePath().normalize();

    private static final Duration STARTUP = Duration.ofSeconds(90);

    private final String name = "cloudforge-managed-test-"
            + UUID.randomUUID().toString().substring(0, 8);

    private final String superuserPassword =
            new SecretGenerator().generateSecret();

    private final String provisionerPassword =
            new SecretGenerator().generateSecret();

    private int port;

    static ManagedPostgresContainer start() throws Exception {

        ManagedPostgresContainer container = new ManagedPostgresContainer();

        try {
            container.run();
            return container;
        } catch (Exception | AssertionError failure) {
            container.close();
            throw failure;
        }
    }

    private void run() throws Exception {

        if (!Files.isRegularFile(INIT_SCRIPT)) {
            throw new IllegalStateException("Missing " + INIT_SCRIPT);
        }

        docker("create",
                "--name", name,
                "--label", "com.cloudforge.probe=1",
                "--tmpfs", "/var/lib/postgresql/data",
                "--env", "POSTGRES_PASSWORD",
                "--env", "PROVISIONER_USER=" + PROVISIONER,
                "--env", "PROVISIONER_PASSWORD",
                "--publish", "127.0.0.1::5432",
                "postgres:17",
                "postgres", "-c", "log_statement=all");

        // Copied rather than mounted, so that a Docker engine in
        // another virtual machine receives the file as well.
        docker("cp", INIT_SCRIPT.toString(),
                name + ":/docker-entrypoint-initdb.d/init-provisioner.sh");
        docker("start", name);

        String mapping = docker("port", name, "5432/tcp").lines()
                .filter(line -> line.startsWith("127.0.0.1:"))
                .findFirst()
                .orElseThrow();
        port = Integer.parseInt(mapping.substring(mapping.indexOf(':') + 1));

        // The role exists only after the init script finished and
        // the server restarted for connections over TCP.
        Instant deadline = Instant.now().plus(STARTUP);
        SQLException last = null;

        while (Instant.now().isBefore(deadline)) {
            try (Connection ignored = connect(
                    "postgres",
                    PROVISIONER,
                    provisionerPassword
            )) {
                return;
            } catch (SQLException failure) {
                last = failure;
                Thread.sleep(250);
            }
        }

        throw new IllegalStateException(
                "The managed server did not start: "
                        + (last == null ? "" : last.getSQLState())
        );
    }

    int port() {
        return port;
    }

    /** Everything the server logged so far. */
    String logs() throws Exception {
        return docker("logs", name);
    }

    String provisionerPassword() {
        return provisionerPassword;
    }

    /** Settings of the provisioning role. */
    ProvisioningProperties provisioner() {
        return settings(PROVISIONER, provisionerPassword);
    }

    /** Settings of the superuser, never used by the platform. */
    ProvisioningProperties superuser() {
        return settings("postgres", superuserPassword);
    }

    ProvisioningProperties settings(String username, String password) {
        return new ProvisioningProperties(
                true,
                5,
                8,
                120,
                new ProvisioningProperties.Server(
                        "127.0.0.1",
                        port,
                        "postgres",
                        username,
                        password
                )
        );
    }

    Connection superuser(String database) throws SQLException {
        return connect(database, "postgres", superuserPassword);
    }

    Connection connect(String database, String user, String password)
            throws SQLException {
        return DriverManager.getConnection(
                "jdbc:postgresql://127.0.0.1:" + port + "/" + database
                        + "?connectTimeout=5",
                user,
                password
        );
    }

    @Override
    public void close() throws Exception {
        try {
            docker("rm", "--force", "--volumes", name);
        } catch (IllegalStateException failure) {
            // Never created, for example when docker run failed.
            if (!failure.getMessage().contains("No such container")) {
                throw failure;
            }
        }
    }

    private String docker(String... arguments) throws Exception {

        List<String> command = new ArrayList<>();
        command.add("docker");
        command.addAll(List.of(arguments));

        ProcessBuilder builder = new ProcessBuilder(command)
                .redirectErrorStream(true);
        // Passed by name, so they appear in no command line.
        builder.environment().put("POSTGRES_PASSWORD", superuserPassword);
        builder.environment().put("PROVISIONER_PASSWORD", provisionerPassword);

        Process process = builder.start();
        byte[] output;

        try {
            output = process.getInputStream().readAllBytes();
        } catch (IOException failure) {
            process.destroyForcibly();
            throw failure;
        }

        if (!process.waitFor(120, TimeUnit.SECONDS)
                || process.exitValue() != 0) {
            process.destroyForcibly();
            throw new IllegalStateException("docker " + arguments[0]
                    + " failed: " + new String(output, StandardCharsets.UTF_8));
        }

        return new String(output, StandardCharsets.UTF_8);
    }
}
