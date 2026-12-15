package com.cloudforge.controlplane.deployment.database;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.common.workload.WorkloadStartPayload;
import com.cloudforge.controlplane.deployment.dto.DeploymentRequest;
import com.cloudforge.controlplane.deployment.dto.DeploymentResult;
import com.cloudforge.controlplane.deployment.exception.IdempotencyConflictException;
import com.cloudforge.controlplane.deployment.service.DeploymentTransaction;
import com.cloudforge.controlplane.workload.database.WorkloadDatabaseTestSupport;
import com.cloudforge.controlplane.workload.exception.PlacementException;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static com.cloudforge.controlplane.workload.exception.PlacementException.Reason.INSUFFICIENT_CPU;
import static com.cloudforge.controlplane.workload.exception.PlacementException.Reason.INSUFFICIENT_MEMORY;
import static com.cloudforge.controlplane.workload.exception.PlacementException.Reason.NODE_NOT_ELIGIBLE;
import static com.cloudforge.controlplane.workload.exception.PlacementException.Reason.PORT_UNAVAILABLE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Atomic creation of deployments and reservations, verified
 * with independent PostgreSQL transactions.
 */
class DeploymentTransactionIntegrationTest
        extends WorkloadDatabaseTestSupport {

    @Autowired
    private DeploymentTransaction deployments;

    @Autowired
    private ObjectMapper objectMapper;

    // ========================================================
    // A. Complete creation
    // ========================================================

    @Test
    void shouldCreateAllRecordsTogether() throws Exception {

        UUID nodeId = createNode(1000, 512);
        DeploymentRequest request = request("web", LIMITS, 18080);

        DeploymentResult result =
                deployments.deploy(nodeId, request);

        assertThat(result.created()).isTrue();
        assertThat(result.nodeId()).isEqualTo(nodeId);

        assertThat(jdbc.queryForMap(
                """
                SELECT r.release_number, r.image, d.idempotency_key,
                       w.desired_state, w.observed_state,
                       s.cpu_millicores, s.memory_mib, s.host_port,
                       s.status
                FROM workloads w
                JOIN deployments d ON d.id = w.deployment_id
                JOIN releases r ON r.id = d.release_id
                JOIN resource_reservations s ON s.workload_id = w.id
                WHERE w.id = ? AND d.id = ?
                """,
                result.workloadId(),
                result.deploymentId()
        )).containsExactlyInAnyOrderEntriesOf(mapOf(
                "release_number", 1,
                "image", "nginx:alpine",
                "idempotency_key", request.idempotencyKey(),
                "desired_state", "RUNNING",
                "observed_state", null,
                "cpu_millicores", 250,
                "memory_mib", 64L,
                "host_port", 18080,
                "status", "ACTIVE"
        ));

        Map<String, Object> command = jdbc.queryForMap(
                """
                SELECT command_type, status, payload::text AS payload
                FROM commands
                WHERE workload_id = ?
                """,
                result.workloadId()
        );

        assertThat(command.get("command_type"))
                .isEqualTo(CommandType.WORKLOAD_START.name());
        assertThat(command.get("status")).isEqualTo("PENDING");
        assertThat(objectMapper.readValue(
                (String) command.get("payload"),
                WorkloadStartPayload.class
        )).isEqualTo(new WorkloadStartPayload(
                result.workloadId(),
                1,
                "nginx:alpine",
                LIMITS,
                new PortMapping(18080, 80)
        ));
    }

    @Test
    void shouldReturnExistingDeploymentForSameKey() {

        UUID nodeId = createNode(1000, 512);
        UUID otherNodeId = createNode(1000, 512);
        DeploymentRequest request = request("web", LIMITS, 18080);

        DeploymentResult first = deployments.deploy(nodeId, request);
        DeploymentResult repeated =
                deployments.deploy(otherNodeId, request);

        assertThat(repeated).isEqualTo(new DeploymentResult(
                first.deploymentId(),
                first.workloadId(),
                nodeId,
                false
        ));
        assertThat(count("workloads", nodeId)).isEqualTo(1);
        assertThat(count("workloads", otherNodeId)).isZero();
    }

    @Test
    void shouldRejectSameKeyForDifferentRequest() {

        UUID nodeId = createNode(1000, 512);
        DeploymentRequest request = request("web", LIMITS, 18080);
        deployments.deploy(nodeId, request);

        DeploymentRequest changed = new DeploymentRequest(
                request.idempotencyKey(),
                request.projectName(),
                request.applicationName(),
                request.image(),
                new ResourceLimits(500, 64),
                request.port()
        );

        assertThatThrownBy(() -> deployments.deploy(nodeId, changed))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThat(count("workloads", nodeId)).isEqualTo(1);
    }

    // ========================================================
    // B. Rejection without side effects
    // ========================================================

    @Test
    void shouldStoreNothingWhenRequestDoesNotFit() {

        UUID nodeId = createNode(1000, 512);

        assertRejected(
                INSUFFICIENT_CPU,
                nodeId,
                request("web", new ResourceLimits(1001, 64), null)
        );
        assertRejected(
                INSUFFICIENT_MEMORY,
                nodeId,
                request("web", new ResourceLimits(250, 513), null)
        );
        assertNothingStored(nodeId);

        // An exact fit is accepted and uses everything.
        deployments.deploy(
                nodeId,
                request("web", new ResourceLimits(1000, 512), null)
        );
        assertRejected(
                INSUFFICIENT_CPU,
                nodeId,
                request("web", new ResourceLimits(10, 6), null)
        );
    }

    @Test
    void shouldRejectReservedPort() {

        UUID nodeId = createNode(1000, 512);
        deployments.deploy(nodeId, request("web", LIMITS, 18080));

        assertRejected(
                PORT_UNAVAILABLE,
                nodeId,
                request("other", LIMITS, 18080)
        );
        assertThat(count("workloads", nodeId)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "status = 'DISABLED'",
            "status = 'SUSPECT'",
            "reconciliation_required = TRUE",
            "last_heartbeat_at = last_heartbeat_at"
                    + " - INTERVAL '31 seconds',"
                    + " created_at = created_at"
                    + " - INTERVAL '31 seconds'"
    })
    void shouldRejectIneligibleNode(String change) {

        UUID nodeId = createNode(1000, 512);
        jdbc.update(
                "UPDATE nodes SET " + change + " WHERE id = ?",
                nodeId
        );

        assertRejected(
                NODE_NOT_ELIGIBLE,
                nodeId,
                request("web", LIMITS, null)
        );
        assertNothingStored(nodeId);
    }

    @Test
    void shouldRejectUnknownNode() {
        assertRejected(
                NODE_NOT_ELIGIBLE,
                UUID.randomUUID(),
                request("web", LIMITS, null)
        );
    }

    /**
     * The command is stored last. Its key is already used by
     * another command, so everything before must be undone.
     */
    @Test
    void shouldRollBackCompletelyWhenLastStepFails() {

        UUID nodeId = createNode(1000, 512);
        DeploymentRequest request = request("web", LIMITS, 18080);
        Timestamp now = Timestamp.from(now());

        jdbc.update(
                """
                INSERT INTO commands (
                    id, node_id, command_type, payload,
                    idempotency_key, initial_available_at,
                    available_at, expires_at, created_at, updated_at
                )
                VALUES (
                    ?, ?, 'NO_OP', '{}', ?, ?, ?,
                    ?::timestamptz + INTERVAL '5 minutes', ?, ?
                )
                """,
                UUID.randomUUID(),
                nodeId,
                request.idempotencyKey(),
                now, now, now, now, now
        );

        assertThatThrownBy(() -> deployments.deploy(nodeId, request))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_commands_idempotency_key");

        assertNothingStored(nodeId);
    }

    // ========================================================
    // C. Concurrent requests
    // ========================================================

    @Test
    void shouldNeverExceedCapacityUnderContention()
            throws Exception {

        UUID nodeId = createNode(1000, 512);

        // Ten requests of 300 millicores compete for 1000.
        List<Callable<DeploymentResult>> calls = new ArrayList<>();

        for (int index = 0; index < 10; index++) {
            DeploymentRequest request = request(
                    "app-" + index,
                    new ResourceLimits(300, 64),
                    18080 + index
            );
            calls.add(() -> deployments.deploy(nodeId, request));
        }

        List<Object> results = runConcurrently(calls);

        assertThat(results)
                .filteredOn(DeploymentResult.class::isInstance)
                .hasSize(3);
        assertThat(reasons(results))
                .hasSize(7)
                .containsOnly(INSUFFICIENT_CPU);
        assertThat(jdbc.queryForObject(
                """
                SELECT SUM(cpu_millicores)
                FROM resource_reservations
                WHERE node_id = ? AND status = 'ACTIVE'
                """,
                Long.class,
                nodeId
        )).isEqualTo(900L);
        assertThat(count("workloads", nodeId)).isEqualTo(3);
        assertThat(count("commands", nodeId)).isEqualTo(3);
    }

    @Test
    void shouldReservePortOnceUnderContention() throws Exception {

        UUID nodeId = createNode(4000, 4096);
        List<Callable<DeploymentResult>> calls = new ArrayList<>();

        for (int index = 0; index < 6; index++) {
            DeploymentRequest request =
                    request("app-" + index, LIMITS, 18080);
            calls.add(() -> deployments.deploy(nodeId, request));
        }

        List<Object> results = runConcurrently(calls);

        assertThat(results)
                .filteredOn(DeploymentResult.class::isInstance)
                .hasSize(1);
        assertThat(reasons(results))
                .hasSize(5)
                .containsOnly(PORT_UNAVAILABLE);
    }

    @Test
    void shouldCreateOneDeploymentForConcurrentRepeats()
            throws Exception {

        UUID nodeId = createNode(4000, 4096);
        DeploymentRequest request = request("web", LIMITS, 18080);

        List<Object> results = runConcurrently(
                Collections.nCopies(
                        6,
                        () -> deployments.deploy(nodeId, request)
                )
        );

        assertThat(results)
                .allSatisfy(result -> assertThat(result)
                        .isInstanceOf(DeploymentResult.class));
        assertThat(results)
                .extracting(result ->
                        ((DeploymentResult) result).deploymentId())
                .containsOnly(
                        ((DeploymentResult) results.getFirst())
                                .deploymentId()
                );
        assertThat(results)
                .filteredOn(result ->
                        ((DeploymentResult) result).created())
                .hasSize(1);
        assertThat(count("workloads", nodeId)).isEqualTo(1);
    }

    @Test
    void shouldNumberConcurrentReleasesOfOneApplication()
            throws Exception {

        List<Callable<DeploymentResult>> calls = new ArrayList<>();

        for (int index = 0; index < 5; index++) {
            UUID nodeId = createNode(1000, 512);
            DeploymentRequest request =
                    request("web", LIMITS, 18080);
            calls.add(() -> deployments.deploy(nodeId, request));
        }

        assertThat(runConcurrently(calls))
                .allSatisfy(result -> assertThat(result)
                        .isInstanceOf(DeploymentResult.class));

        assertThat(jdbc.queryForList(
                """
                SELECT r.release_number
                FROM releases r
                JOIN applications a ON a.id = r.application_id
                JOIN projects p ON p.id = a.project_id
                WHERE p.name = ?
                ORDER BY r.release_number
                """,
                Integer.class,
                projectName
        )).containsExactly(1, 2, 3, 4, 5);
    }

    /**
     * The node is disabled while the deployment waits for its
     * lock. The deployment must use the state after the wait.
     */
    @Test
    void shouldUseNodeStateAfterWaitingForLock() throws Exception {

        UUID nodeId = createNode(1000, 512);
        DeploymentRequest request = request("web", LIMITS, null);

        CompletableFuture<DeploymentResult> waiting =
                transaction.execute(status -> {

                    jdbc.update(
                            "UPDATE nodes SET status = 'DISABLED'"
                                    + " WHERE id = ?",
                            nodeId
                    );

                    CompletableFuture<DeploymentResult> result =
                            CompletableFuture.supplyAsync(() ->
                                    deployments.deploy(
                                            nodeId,
                                            request
                                    ));

                    awaitBlockedTransaction();

                    return result;
                });

        assertThatThrownBy(() -> waiting.get(30, TimeUnit.SECONDS))
                .cause()
                .isInstanceOf(PlacementException.class)
                .hasMessageContaining(NODE_NOT_ELIGIBLE.name());
        assertNothingStored(nodeId);
    }

    // ========================================================
    // D. Helpers
    // ========================================================

    private void assertRejected(
            PlacementException.Reason reason,
            UUID nodeId,
            DeploymentRequest request
    ) {
        assertThatThrownBy(() -> deployments.deploy(nodeId, request))
                .isInstanceOfSatisfying(
                        PlacementException.class,
                        rejection -> assertThat(rejection.getReason())
                                .isEqualTo(reason)
                );
    }

    private void assertNothingStored(UUID nodeId) {
        assertThat(count("workloads", nodeId)).isZero();
        assertThat(count("resource_reservations", nodeId)).isZero();
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM projects WHERE name = ?",
                Long.class,
                projectName
        )).isZero();
    }

    private static List<PlacementException.Reason> reasons(
            List<Object> results
    ) {
        return results.stream()
                .filter(PlacementException.class::isInstance)
                .map(result -> ((PlacementException) result)
                        .getReason())
                .toList();
    }

    private static Map<String, Object> mapOf(Object... entries) {

        Map<String, Object> map = new HashMap<>();

        for (int index = 0; index < entries.length; index += 2) {
            map.put((String) entries[index], entries[index + 1]);
        }

        return map;
    }
}
