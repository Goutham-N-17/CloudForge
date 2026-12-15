package com.cloudforge.controlplane.deployment.controller;

import com.cloudforge.controlplane.command.domain.CommandRecoveryOutcome;
import com.cloudforge.controlplane.command.service.CommandRecoveryTransaction;
import com.cloudforge.controlplane.workload.exception.PlacementException;

import com.fasterxml.jackson.databind.JsonNode;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Deploys, restarts and stops a workload through the operator
 * API and executes its commands through the Agent API.
 */
class DeploymentLifecycleApiIntegrationTest
        extends DeploymentApiTestSupport {

    @Autowired
    private CommandRecoveryTransaction recovery;

    private UUID nodeId;

    private String credential;

    @BeforeEach
    void createNodeWithCredential() {
        nodeId = createNode(250, 64);
        credential = issueCredential(nodeId);
    }

    // ========================================================
    // Normal operation
    // ========================================================

    @Test
    void shouldReleaseResourcesOnlyAfterConfirmedStop()
            throws Exception {

        UUID deployment = deployed("web");

        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");
        assertOperation(
                deployment, "WORKLOAD_START", "SUCCEEDED", "RUNNING"
        );

        operate("restart", deployment, UUID.randomUUID())
                .andExpect(status().isAccepted());
        complete(nodeId, credential, "WORKLOAD_RESTART", "RUNNING");

        operate("stop", deployment, UUID.randomUUID())
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.desiredState")
                        .value("STOPPED"));
        assertThat(activeReservations(nodeId)).isEqualTo(1);

        JsonNode stop =
                claimed(nodeId, credential, "WORKLOAD_STOP");
        assertThat(activeReservations(nodeId)).isEqualTo(1);

        reportState(stop, credential, "EXITED")
                .andExpect(status().isOk());
        assertThat(activeReservations(nodeId)).isZero();

        // The same result again must not change anything.
        reportState(stop, credential, "EXITED")
                .andExpect(status().isOk());
        assertOperation(
                deployment, "WORKLOAD_STOP", "SUCCEEDED", "STOPPED"
        );

        // The container may be gone, so it is started, not restarted.
        operate("restart", deployment, UUID.randomUUID())
                .andExpect(status().isAccepted());
        assertThat(activeReservations(nodeId)).isEqualTo(1);
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");

        assertThat(count("workloads", nodeId)).isEqualTo(1);
        assertThat(count("commands", nodeId)).isEqualTo(4);
    }

    @Test
    void shouldRejectStopResultOfRunningContainer()
            throws Exception {

        UUID deployment = deployed("web");
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");
        operate("stop", deployment, UUID.randomUUID());

        JsonNode stop =
                claimed(nodeId, credential, "WORKLOAD_STOP");

        reportState(stop, credential, "RUNNING")
                .andExpect(status().isBadRequest());

        assertThat(activeReservations(nodeId)).isEqualTo(1);
        assertOperation(
                deployment, "WORKLOAD_STOP", "CLAIMED", "STOPPED"
        );
    }

    // ========================================================
    // Failed operation
    // ========================================================

    @Test
    void shouldKeepResourcesOfFailedStartUntilStopped()
            throws Exception {

        UUID deployment = deployed("web");

        reportFailure(
                claimed(nodeId, credential, "WORKLOAD_START"),
                credential,
                "IMAGE_PULL_FAILED"
        ).andExpect(status().isOk());

        assertOperation(
                deployment, "WORKLOAD_START", "FAILED", "RUNNING"
        );
        assertThat(deployment(deployment).get("lastOperation")
                .get("errorCode").asText())
                .isEqualTo("IMAGE_PULL_FAILED");
        assertThat(activeReservations(nodeId)).isEqualTo(1);

        // A restart after a failure starts again.
        operate("restart", deployment, UUID.randomUUID())
                .andExpect(status().isAccepted());
        reportFailure(
                claimed(nodeId, credential, "WORKLOAD_START"),
                credential,
                "IMAGE_PULL_FAILED"
        ).andExpect(status().isOk());

        operate("stop", deployment, UUID.randomUUID());
        complete(nodeId, credential, "WORKLOAD_STOP", "ABSENT");

        assertThat(activeReservations(nodeId)).isZero();
    }

    @Test
    void shouldKeepResourcesOfFailedStop() throws Exception {

        UUID deployment = deployed("web");
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");
        operate("stop", deployment, UUID.randomUUID());

        reportFailure(
                claimed(nodeId, credential, "WORKLOAD_STOP"),
                credential,
                "RUNTIME_UNAVAILABLE"
        ).andExpect(status().isOk());

        assertThat(activeReservations(nodeId)).isEqualTo(1);

        operate("stop", deployment, UUID.randomUUID());
        complete(nodeId, credential, "WORKLOAD_STOP", "EXITED");

        assertThat(activeReservations(nodeId)).isZero();
    }

    // ========================================================
    // Conflicting and repeated requests
    // ========================================================

    @Test
    void shouldRefuseOperationWhileAnotherIsActive()
            throws Exception {

        UUID deployment = deployed("web");

        for (String operation : new String[] {"stop", "restart"}) {
            operate(operation, deployment, UUID.randomUUID())
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code")
                            .value("OPERATION_IN_PROGRESS"));
        }

        assertThat(count("commands", nodeId)).isEqualTo(1);
        assertThat(deployment(deployment).get("desiredState")
                .asText()).isEqualTo("RUNNING");
    }

    @Test
    void shouldAcceptRepeatedOperationKeyOnce() throws Exception {

        UUID deployKey = UUID.randomUUID();
        UUID stopKey = UUID.randomUUID();
        UUID deployment = UUID.fromString(read(
                deploy(deployKey, deployBody("web"))
        ).get("deploymentId").asText());
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");

        operate("stop", deployment, stopKey)
                .andExpect(status().isAccepted());
        operate("stop", deployment, stopKey)
                .andExpect(status().isAccepted());
        assertThat(count("commands", nodeId)).isEqualTo(2);

        // Keys of another operation must not be accepted.
        for (UUID key : List.of(stopKey, deployKey)) {
            operate("restart", deployment, key)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code")
                            .value("IDEMPOTENCY_CONFLICT"));
        }

        complete(nodeId, credential, "WORKLOAD_STOP", "EXITED");
        operate("stop", deployment, stopKey)
                .andExpect(status().isAccepted());

        // Nothing is left to stop.
        operate("stop", deployment, UUID.randomUUID())
                .andExpect(status().isAccepted());
        assertThat(count("commands", nodeId)).isEqualTo(2);
    }

    @Test
    void shouldCreateOneCommandForConcurrentOperations()
            throws Exception {

        UUID deployment = deployed("web");
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");

        List<Callable<Integer>> calls = List.of(
                () -> statusOf("stop", deployment),
                () -> statusOf("stop", deployment),
                () -> statusOf("restart", deployment),
                () -> statusOf("restart", deployment)
        );

        assertThat(runConcurrently(calls))
                .containsExactlyInAnyOrder(202, 409, 409, 409);
        assertThat(count("commands", nodeId)).isEqualTo(2);
    }

    private int statusOf(String operation, UUID deployment)
            throws Exception {

        return operate(operation, deployment, UUID.randomUUID())
                .andReturn()
                .getResponse()
                .getStatus();
    }

    // ========================================================
    // Node conditions
    // ========================================================

    @Test
    void shouldNotRestartWithoutFreeCapacity() throws Exception {

        UUID first = deployed("first");
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");
        operate("stop", first, UUID.randomUUID());
        complete(nodeId, credential, "WORKLOAD_STOP", "EXITED");

        deployed("second");

        operate("restart", first, UUID.randomUUID())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(
                        PlacementException.Reason
                                .INSUFFICIENT_CPU.name()
                ));
        assertOperation(
                first, "WORKLOAD_STOP", "SUCCEEDED", "STOPPED"
        );
        assertThat(activeReservations(nodeId)).isEqualTo(1);
    }

    @Test
    void shouldStartOnlyOnReconciledNode() throws Exception {

        UUID deployment = deployed("web");

        setReconciliationRequired(true);
        claim(nodeId, credential)
                .andExpect(status().isNoContent());

        setReconciliationRequired(false);
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");

        // Stopping cannot create a duplicate container.
        setReconciliationRequired(true);
        operate("restart", deployment, UUID.randomUUID())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("NODE_NOT_ELIGIBLE"));
        operate("stop", deployment, UUID.randomUUID())
                .andExpect(status().isAccepted());
        complete(nodeId, credential, "WORKLOAD_STOP", "EXITED");

        assertThat(activeReservations(nodeId)).isZero();
    }

    private void setReconciliationRequired(boolean required) {
        jdbc.update(
                "UPDATE nodes SET reconciliation_required = ?"
                        + " WHERE id = ?",
                required,
                nodeId
        );
    }

    // ========================================================
    // Lost results
    // ========================================================

    @Test
    void shouldRetryStartAndStopAfterLostResult()
            throws Exception {

        UUID deployment = deployed("web");
        JsonNode lost =
                claimed(nodeId, credential, "WORKLOAD_START");

        assertThat(expireLease(lost))
                .isEqualTo(CommandRecoveryOutcome.RETRY_SCHEDULED);

        // The result of the first attempt came too late.
        reportState(lost, credential, "RUNNING")
                .andExpect(status().isConflict());

        makeRetryAvailable();
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");

        operate("stop", deployment, UUID.randomUUID());
        lost = claimed(nodeId, credential, "WORKLOAD_STOP");

        assertThat(expireLease(lost))
                .isEqualTo(CommandRecoveryOutcome.RETRY_SCHEDULED);
        reportState(lost, credential, "EXITED")
                .andExpect(status().isConflict());
        assertThat(activeReservations(nodeId)).isEqualTo(1);

        makeRetryAvailable();
        complete(nodeId, credential, "WORKLOAD_STOP", "EXITED");
        assertThat(activeReservations(nodeId)).isZero();
    }

    @Test
    void shouldNotRepeatRestartAfterLostResult() throws Exception {

        UUID deployment = deployed("web");
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");
        operate("restart", deployment, UUID.randomUUID());

        JsonNode lost =
                claimed(nodeId, credential, "WORKLOAD_RESTART");

        assertThat(expireLease(lost)).isEqualTo(
                CommandRecoveryOutcome.RECONCILIATION_REQUIRED
        );
        assertOperation(
                deployment,
                "WORKLOAD_RESTART",
                "RECONCILING",
                "RUNNING"
        );

        makeRetryAvailable();
        claim(nodeId, credential)
                .andExpect(status().isNoContent());
        assertThat(activeReservations(nodeId)).isEqualTo(1);
    }

    @Test
    void shouldResolveUnansweredRestartThroughInventory()
            throws Exception {

        UUID deployment = deployed("web");
        complete(nodeId, credential, "WORKLOAD_START", "RUNNING");
        operate("restart", deployment, UUID.randomUUID());
        expireLease(claimed(nodeId, credential, "WORKLOAD_RESTART"));

        operate("stop", deployment, UUID.randomUUID())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code")
                        .value("OPERATION_IN_PROGRESS"));

        Map<String, Object> container = new LinkedHashMap<>();
        container.put("workloadId",
                deployment(deployment).get("workloadId"));
        container.put("generation", 1);
        container.put("state", "RUNNING");
        container.put("runtimeId", "c".repeat(64));
        container.put("exitCode", null);

        Map<String, Object> inventory = new LinkedHashMap<>();
        inventory.put("registrationEpoch", 1);
        inventory.put("sequence", 1);
        inventory.put("containers", List.of(container));
        inventory.put("undetermined", List.of());
        inventory.put("unidentifiedContainers", 0);

        mvc.perform(post(
                        "/api/v1/agents/{node}/workloads/inventory",
                        nodeId
                )
                        .header(
                                HttpHeaders.AUTHORIZATION,
                                "Bearer " + credential
                        )
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(inventory)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.matching").value(1))
                .andExpect(jsonPath("$.resolvedCommands").value(1));

        // The restart may or may not have happened.
        assertOperation(
                deployment, "WORKLOAD_RESTART", "FAILED", "RUNNING"
        );

        operate("stop", deployment, UUID.randomUUID())
                .andExpect(status().isAccepted());
        complete(nodeId, credential, "WORKLOAD_STOP", "EXITED");
        assertThat(activeReservations(nodeId)).isZero();
    }

    /**
     * Moves the commands of the node into the past and recovers
     * the expired lease.
     */
    private CommandRecoveryOutcome expireLease(
            JsonNode assignment
    ) {
        jdbc.update("""
                UPDATE command_attempts
                SET claimed_at = claimed_at - INTERVAL '6 minutes',
                    lease_expires_at =
                        lease_expires_at - INTERVAL '6 minutes',
                    finished_at =
                        finished_at - INTERVAL '6 minutes',
                    updated_at = updated_at - INTERVAL '6 minutes'
                WHERE command_id IN (
                    SELECT id FROM commands WHERE node_id = ?
                )
                """, nodeId);
        jdbc.update("""
                UPDATE commands
                SET created_at = created_at - INTERVAL '6 minutes',
                    initial_available_at =
                        initial_available_at
                            - INTERVAL '6 minutes',
                    available_at =
                        available_at - INTERVAL '6 minutes',
                    expires_at = expires_at - INTERVAL '6 minutes',
                    completed_at =
                        completed_at - INTERVAL '6 minutes',
                    updated_at = updated_at - INTERVAL '6 minutes'
                WHERE node_id = ?
                """, nodeId);

        return recovery.recoverExpiredLease(UUID.fromString(
                assignment.get("attemptId").asText()
        ));
    }

    /**
     * Skips the delay before the next attempt.
     */
    private void makeRetryAvailable() {
        jdbc.update("""
                UPDATE commands
                SET available_at = updated_at
                WHERE node_id = ? AND status = 'PENDING'
                """, nodeId);
    }
}
