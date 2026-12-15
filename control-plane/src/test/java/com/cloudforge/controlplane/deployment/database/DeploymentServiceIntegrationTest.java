package com.cloudforge.controlplane.deployment.database;

import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.deployment.dto.DeploymentRequest;
import com.cloudforge.controlplane.deployment.dto.DeploymentResult;
import com.cloudforge.controlplane.deployment.exception.IdempotencyConflictException;
import com.cloudforge.controlplane.deployment.service.DeploymentService;
import com.cloudforge.controlplane.workload.database.WorkloadDatabaseTestSupport;
import com.cloudforge.controlplane.workload.exception.PlacementException.Reason;
import com.cloudforge.controlplane.workload.exception.UnschedulableWorkloadException;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Placement over several nodes with concurrent requests.
 */
class DeploymentServiceIntegrationTest
        extends WorkloadDatabaseTestSupport {

    @Autowired
    private DeploymentService deployments;

    @Test
    void shouldFillAllNodesWithoutExceedingAny() throws Exception {

        UUID small = createNode(1000, 4096);
        UUID medium = createNode(1500, 4096);
        UUID large = createNode(2000, 4096);
        List<Callable<DeploymentResult>> calls = new ArrayList<>();

        // Nine of the sixteen requests fit: two, three and four.
        for (int index = 0; index < 16; index++) {
            DeploymentRequest request = request(
                    "app-" + index,
                    new ResourceLimits(500, 64),
                    null
            );
            calls.add(() -> deployments.deploy(request));
        }

        List<Object> results = runConcurrently(calls);

        assertThat(results)
                .filteredOn(DeploymentResult.class::isInstance)
                .hasSize(9);
        assertThat(results.stream()
                .filter(UnschedulableWorkloadException.class
                        ::isInstance)
                .map(failure -> ((UnschedulableWorkloadException)
                        failure)
                        .getRejections()
                        .get(Reason.INSUFFICIENT_CPU)))
                .hasSize(7)
                .containsOnly(3L);
        assertThat(count("workloads", small)).isEqualTo(2);
        assertThat(count("workloads", medium)).isEqualTo(3);
        assertThat(count("workloads", large)).isEqualTo(4);
    }

    @Test
    void shouldReturnExistingDeploymentWithoutFreeCapacity() {

        UUID nodeId = createNode(250, 64);
        DeploymentRequest request = request("web", LIMITS, null);

        DeploymentResult first = deployments.deploy(request);

        assertThatThrownBy(() ->
                deployments.deploy(request("web", LIMITS, null)))
                .isInstanceOf(UnschedulableWorkloadException.class);
        assertThat(deployments.deploy(request))
                .isEqualTo(new DeploymentResult(
                        first.deploymentId(),
                        first.workloadId(),
                        nodeId,
                        false
                ));
        assertThat(count("workloads", nodeId)).isEqualTo(1);
    }

    /**
     * Different applications use different application locks, so
     * only the unique constraint detects the shared key.
     */
    @Test
    void shouldAcceptKeyOnceForDifferentApplications()
            throws Exception {

        createNode(8000, 8192);
        UUID key = UUID.randomUUID();
        List<Callable<DeploymentResult>> calls = new ArrayList<>();

        for (int index = 0; index < 6; index++) {
            DeploymentRequest content =
                    request("app-" + index, LIMITS, null);
            DeploymentRequest request = new DeploymentRequest(
                    key,
                    content.projectName(),
                    content.applicationName(),
                    content.image(),
                    content.limits(),
                    content.port()
            );
            calls.add(() -> deployments.deploy(request));
        }

        List<Object> results = runConcurrently(calls);

        assertThat(results)
                .filteredOn(DeploymentResult.class::isInstance)
                .hasSize(1);
        assertThat(results)
                .filteredOn(
                        IdempotencyConflictException.class::isInstance
                )
                .hasSize(5);
    }

    @Test
    void shouldRefuseSurroundingTransaction() {
        assertThatThrownBy(() -> transaction.execute(status ->
                deployments.deploy(request("web", LIMITS, null))))
                .isInstanceOf(IllegalTransactionStateException.class);
    }
}
