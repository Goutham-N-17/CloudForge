package com.cloudforge.controlplane.workload.database;

import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.deployment.dto.DeploymentRequest;
import com.cloudforge.controlplane.security.SecretGenerator;
import com.cloudforge.controlplane.security.SecretHasher;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Committed fixtures for tests that use several independent
 * transactions. Removes only the rows of its own nodes and its
 * own project.
 */
@SpringBootTest
@ActiveProfiles("test")
public abstract class WorkloadDatabaseTestSupport {

    protected static final ResourceLimits LIMITS =
            new ResourceLimits(250, 64);

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected Clock clock;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private SecretGenerator secretGenerator;

    @Autowired
    private SecretHasher secretHasher;

    protected TransactionTemplate transaction;

    protected final String projectName =
            "test-" + UUID.randomUUID();

    private final List<UUID> nodeIds = new ArrayList<>();

    @BeforeEach
    void requireTestDatabase() {
        assertThat(jdbc.queryForObject(
                "SELECT current_database()",
                String.class
        )).isEqualTo("cloudforge_test");

        transaction = new TransactionTemplate(transactionManager);
    }

    @AfterEach
    void removeFixtures() {

        for (UUID nodeId : nodeIds) {

            jdbc.update("""
                    DELETE FROM command_attempts
                    WHERE command_id IN (
                        SELECT id FROM commands WHERE node_id = ?
                    )
                    """, nodeId);
            jdbc.update(
                    "DELETE FROM commands WHERE node_id = ?",
                    nodeId
            );
            jdbc.update(
                    "DELETE FROM resource_reservations"
                            + " WHERE node_id = ?",
                    nodeId
            );
            jdbc.update("""
                    DELETE FROM workload_events
                    WHERE workload_id IN (
                        SELECT id FROM workloads WHERE node_id = ?
                    )
                    """, nodeId);
            jdbc.update(
                    "DELETE FROM workloads WHERE node_id = ?",
                    nodeId
            );
        }

        jdbc.update("""
                DELETE FROM deployments
                WHERE release_id IN (
                    SELECT r.id
                    FROM releases r
                    JOIN applications a ON a.id = r.application_id
                    JOIN projects p ON p.id = a.project_id
                    WHERE p.name = ?
                )
                """, projectName);
        jdbc.update("""
                DELETE FROM releases
                WHERE application_id IN (
                    SELECT a.id
                    FROM applications a
                    JOIN projects p ON p.id = a.project_id
                    WHERE p.name = ?
                )
                """, projectName);
        jdbc.update("""
                DELETE FROM applications
                WHERE project_id IN (
                    SELECT id FROM projects WHERE name = ?
                )
                """, projectName);
        jdbc.update(
                "DELETE FROM projects WHERE name = ?",
                projectName
        );

        for (UUID nodeId : nodeIds) {
            jdbc.update(
                    "DELETE FROM node_credentials WHERE node_id = ?",
                    nodeId
            );
            jdbc.update(
                    "DELETE FROM node_metrics WHERE node_id = ?",
                    nodeId
            );
            jdbc.update("DELETE FROM nodes WHERE id = ?", nodeId);
        }
    }

    // ========================================================
    // Fixtures
    // ========================================================

    /**
     * Commits a ready and reconciled node whose capacity, after
     * the default headroom, is exactly the given amount.
     */
    protected UUID createNode(
            int allocatableCpuMillicores,
            long allocatableMemoryMib
    ) {
        UUID nodeId = UUID.randomUUID();
        Timestamp now = Timestamp.from(now());

        jdbc.update(
                """
                INSERT INTO nodes (
                    id, node_name, hostname, platform, architecture,
                    agent_version, cpu_capacity_millicores,
                    memory_capacity_mib, status,
                    last_heartbeat_sequence, last_heartbeat_at,
                    reconciliation_required, status_changed_at,
                    created_at, updated_at
                )
                VALUES (
                    ?, ?, 'test-host', 'Linux', 'x86_64',
                    '0.1.0-SNAPSHOT', ?, ?, 'READY', 1, ?, FALSE,
                    ?, ?, ?
                )
                """,
                nodeId,
                "workload-test-" + nodeId,
                allocatableCpuMillicores + 500,
                allocatableMemoryMib + 512,
                now, now, now, now
        );

        nodeIds.add(nodeId);

        return nodeId;
    }

    /**
     * Commits a credential for a node and returns its raw value.
     */
    protected String issueCredential(UUID nodeId) {

        String credential = secretGenerator.generateSecret();

        jdbc.update(
                """
                INSERT INTO node_credentials (
                    id, node_id, credential_hash, created_at
                )
                VALUES (?, ?, ?, ?)
                """,
                UUID.randomUUID(),
                nodeId,
                secretHasher.hash(credential),
                Timestamp.from(now())
        );

        return credential;
    }

    protected DeploymentRequest request(
            String applicationName,
            ResourceLimits limits,
            Integer hostPort
    ) {
        return new DeploymentRequest(
                UUID.randomUUID(),
                projectName,
                applicationName,
                new ImageReference("nginx:alpine"),
                limits,
                hostPort == null
                        ? null
                        : new PortMapping(hostPort, 80)
        );
    }

    protected Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    protected long count(String table, UUID nodeId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + table
                        + " WHERE node_id = ?",
                Long.class,
                nodeId
        );
    }

    /**
     * Waits until another database session waits for a lock.
     */
    protected void awaitBlockedTransaction() {

        for (int attempt = 0; attempt < 200; attempt++) {

            Long waiting = jdbc.queryForObject(
                    """
                    SELECT COUNT(*)
                    FROM pg_stat_activity
                    WHERE datname = current_database()
                      AND wait_event_type = 'Lock'
                    """,
                    Long.class
            );

            if (waiting != null && waiting > 0) {
                return;
            }

            try {
                Thread.sleep(25);
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(exception);
            }
        }

        throw new IllegalStateException(
                "No transaction waited for a lock"
        );
    }

    /**
     * Runs all calls at the same time and returns each result
     * or the exception it ended with.
     */
    protected static List<Object> runConcurrently(
            List<? extends Callable<?>> calls
    ) throws Exception {

        CyclicBarrier barrier = new CyclicBarrier(calls.size());
        List<Object> results = new ArrayList<>();

        try (ExecutorService executor =
                Executors.newFixedThreadPool(calls.size())) {

            List<Future<Object>> futures = new ArrayList<>();

            for (Callable<?> call : calls) {
                futures.add(executor.submit(() -> {
                    barrier.await(10, TimeUnit.SECONDS);
                    try {
                        return call.call();
                    } catch (RuntimeException exception) {
                        return exception;
                    }
                }));
            }

            for (Future<Object> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
        }

        return results;
    }
}
