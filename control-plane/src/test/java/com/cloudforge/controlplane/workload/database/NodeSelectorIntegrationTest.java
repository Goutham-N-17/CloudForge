package com.cloudforge.controlplane.workload.database;

import com.cloudforge.controlplane.deployment.service.DeploymentTransaction;
import com.cloudforge.controlplane.workload.dto.NodeSelection;
import com.cloudforge.controlplane.workload.exception.PlacementException.Reason;
import com.cloudforge.controlplane.workload.service.NodeSelector;

import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Node filtering and order, read from PostgreSQL.
 */
class NodeSelectorIntegrationTest extends WorkloadDatabaseTestSupport {

    @Autowired
    private NodeSelector selector;

    @Autowired
    private DeploymentTransaction deployments;

    @Test
    void shouldPreferNodeWithLargestFreeShare() {

        // Free after the request: 75 %, 90 % and 50 %.
        UUID medium = createNode(1000, 4096);
        UUID large = createNode(2500, 4096);
        UUID littleMemory = createNode(8000, 128);

        assertThat(selector.select(LIMITS, null).nodeIds())
                .containsExactly(large, medium, littleMemory);
    }

    @Test
    void shouldConsiderActiveReservationsOnly() {

        UUID used = createNode(1000, 1024);
        UUID free = createNode(1000, 1024);
        deployments.deploy(used, request("web", LIMITS, 18080));

        assertThat(selector.select(LIMITS, null).nodeIds())
                .containsExactly(free, used);
        assertThat(selector.select(LIMITS, 18080).nodeIds())
                .containsExactly(free);

        jdbc.update(
                """
                UPDATE resource_reservations
                SET status = 'RELEASED', released_at = reserved_at
                WHERE node_id = ?
                """,
                used
        );

        assertThat(selector.select(LIMITS, 18080).nodeIds())
                .containsExactlyElementsOf(
                        Stream.of(used, free).sorted().toList()
                );
    }

    @Test
    void shouldOrderEqualNodesById() {

        List<UUID> nodeIds = Stream
                .generate(() -> createNode(1000, 1024))
                .limit(5)
                .sorted()
                .toList();

        assertThat(selector.select(LIMITS, null).nodeIds())
                .isEqualTo(nodeIds);
    }

    @Test
    void shouldCountUnsuitableNodesByReason() {

        UUID suitable = createNode(1000, 1024);
        UUID portUsed = createNode(1000, 1024);
        createNode(100, 1024);
        createNode(1000, 32);
        deployments.deploy(portUsed, request("web", LIMITS, 18080));

        for (String change : List.of(
                "status = 'DISABLED'",
                "reconciliation_required = TRUE",
                "last_heartbeat_at = last_heartbeat_at"
                        + " - INTERVAL '31 seconds',"
                        + " created_at = created_at"
                        + " - INTERVAL '31 seconds'"
        )) {
            jdbc.update(
                    "UPDATE nodes SET " + change + " WHERE id = ?",
                    createNode(1000, 1024)
            );
        }

        NodeSelection selection = selector.select(LIMITS, 18080);

        assertThat(selection.nodeIds()).containsExactly(suitable);
        assertThat(selection.rejections())
                .containsEntry(Reason.INSUFFICIENT_CPU, 1L)
                .containsEntry(Reason.INSUFFICIENT_MEMORY, 1L)
                .containsEntry(Reason.PORT_UNAVAILABLE, 1L);

        // The database may contain nodes of other tests.
        assertThat(selection.rejections()
                .get(Reason.NODE_NOT_ELIGIBLE))
                .isGreaterThanOrEqualTo(3L);
    }
}
