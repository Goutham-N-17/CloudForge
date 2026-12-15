package com.cloudforge.controlplane.workload.database;

import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.deployment.service.DeploymentTransaction;
import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.workload.exception.PlacementException;
import com.cloudforge.controlplane.workload.service.ResourceReservationService;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Release, renewed reservation and required node lock.
 */
class ResourceReservationIntegrationTest
        extends WorkloadDatabaseTestSupport {

    @Autowired
    private ResourceReservationService reservations;

    @Autowired
    private DeploymentTransaction deployments;

    @Autowired
    private NodeRepository nodes;

    private UUID nodeId;

    private UUID workloadId;

    @BeforeEach
    void deployOneWorkload() {
        nodeId = createNode(1000, 512);
        workloadId = deployments.deploy(
                nodeId,
                request("web", LIMITS, 18080)
        ).workloadId();
    }

    @Test
    void shouldReleaseExactlyOnceUnderContention()
            throws Exception {

        List<Object> results = runConcurrently(
                Collections.nCopies(5, this::release)
        );

        assertThat(results)
                .containsExactlyInAnyOrder(
                        true, false, false, false, false
                );
        assertThat(reservationStates())
                .containsExactly("RELEASED");
    }

    @Test
    void shouldReuseReleasedCapacityAndPort() {

        ResourceLimits everything = new ResourceLimits(1000, 512);

        assertThatThrownBy(() -> reserve(everything))
                .isInstanceOf(PlacementException.class);

        assertThat(release()).isTrue();
        reserve(everything);

        assertThat(reservationStates())
                .containsExactly("RELEASED", "ACTIVE");
    }

    @Test
    void shouldUndoReleaseWithSurroundingTransaction() {

        transaction.executeWithoutResult(status -> {
            assertThat(reservations.release(
                    lockNode(),
                    workloadId,
                    now()
            )).isTrue();
            status.setRollbackOnly();
        });

        assertThat(reservationStates()).containsExactly("ACTIVE");
    }

    /**
     * A node can register again with less capacity than its
     * workloads have reserved.
     */
    @Test
    void shouldAcceptNothingAfterCapacityShrinks() {

        jdbc.update(
                "UPDATE nodes SET cpu_capacity_millicores = 600"
                        + " WHERE id = ?",
                nodeId
        );

        assertThatThrownBy(() -> deployments.deploy(
                nodeId,
                request("other", new ResourceLimits(10, 6), null)
        ))
                .isInstanceOf(PlacementException.class)
                .hasMessageContaining("INSUFFICIENT_CPU");
        assertThat(reservationStates()).containsExactly("ACTIVE");
    }

    @Test
    void shouldRequireTransactionAndNodeLock() {

        Node detached = nodes.findById(nodeId).orElseThrow();

        assertThatThrownBy(() -> reservations.release(
                detached,
                workloadId,
                now()
        )).isInstanceOf(IllegalTransactionStateException.class);

        transaction.executeWithoutResult(status -> {

            Node unlocked = nodes.findById(nodeId).orElseThrow();

            assertThatThrownBy(() -> reservations.release(
                    unlocked,
                    workloadId,
                    now()
            )).isInstanceOf(IllegalStateException.class);
            status.setRollbackOnly();
        });

        assertThat(reservationStates()).containsExactly("ACTIVE");
    }

    // ========================================================
    // Helpers
    // ========================================================

    private Boolean release() {
        return transaction.execute(status -> reservations.release(
                lockNode(),
                workloadId,
                now()
        ));
    }

    private void reserve(ResourceLimits limits) {
        transaction.executeWithoutResult(status ->
                reservations.reserve(
                        lockNode(),
                        workloadId,
                        limits,
                        18080,
                        now()
                ));
    }

    private Node lockNode() {
        return nodes.findByIdForUpdate(nodeId).orElseThrow();
    }

    private List<String> reservationStates() {
        return jdbc.queryForList(
                """
                SELECT status
                FROM resource_reservations
                WHERE workload_id = ?
                ORDER BY reserved_at
                """,
                String.class,
                workloadId
        );
    }
}
