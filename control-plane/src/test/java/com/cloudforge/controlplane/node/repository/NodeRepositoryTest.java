package com.cloudforge.controlplane.node.repository;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.entity.Node;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class NodeRepositoryTest {

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // ========================================================
    // A. Deterministic test configuration
    // ========================================================

    private static final Instant TEST_TIME =
            Instant.parse("2026-11-28T10:00:00Z");

    @BeforeEach
    void verifyTestDatabase() {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertThat(database)
                .isEqualTo("cloudforge_test");
    }

    // ========================================================
    // B. Test data helpers
    // ========================================================

    private Node createNode(String prefix) {

        return new Node(
                prefix + "-" + UUID.randomUUID(),
                "test-host",
                "linux",
                "amd64",
                "Ubuntu 24.04",
                "0.1.0",
                4000,
                8192L,
                102400L,
                TEST_TIME
        );
    }

    private Node persistAndReload(Node node) {

        Node saved = nodeRepository.saveAndFlush(node);

        UUID nodeId = saved.getId();

        entityManager.clear();

        return nodeRepository.findById(nodeId)
                .orElseThrow();
    }

    // ========================================================
    // C. Entity persistence tests
    // ========================================================

    @Test
    void shouldGenerateUuidAndVersion() {

        Node node = createNode("identity");

        assertThat(node.getId()).isNull();

        Node saved = persistAndReload(node);

        assertThat(saved.getId())
                .isNotNull();

        assertThat(saved.getVersion())
                .isEqualTo(0L);
    }

    @Test
    void shouldPersistAndRetrieveNodeIdentity() {

        Node node = createNode("registration");

        Node saved = persistAndReload(node);

        assertThat(saved.getNodeName())
                .isEqualTo(node.getNodeName());

        assertThat(saved.getHostname())
                .isEqualTo("test-host");

        assertThat(saved.getPlatform())
                .isEqualTo("linux");

        assertThat(saved.getArchitecture())
                .isEqualTo("amd64");

        assertThat(saved.getOsVersion())
                .isEqualTo("Ubuntu 24.04");

        assertThat(saved.getAgentVersion())
                .isEqualTo("0.1.0");
    }

    @Test
    void shouldInitializeRegistrationState() {

        Node saved = persistAndReload(
                createNode("lifecycle")
        );

        assertThat(saved.getStatus())
                .isEqualTo(NodeStatus.REGISTERING);

        assertThat(saved.getRegistrationEpoch())
                .isEqualTo(1L);

        assertThat(saved.getLastHeartbeatSequence())
                .isZero();

        assertThat(saved.isReconciliationRequired())
                .isTrue();

        assertThat(saved.isRemoved())
                .isFalse();

        assertThat(saved.isSchedulable())
                .isFalse();
    }

    @Test
    void shouldPersistResourceCapacity() {

        Node saved = persistAndReload(
                createNode("capacity")
        );

        assertThat(saved.getCpuCapacityMillicores())
                .isEqualTo(4000);

        assertThat(saved.getMemoryCapacityMib())
                .isEqualTo(8192L);

        assertThat(saved.getDiskCapacityMib())
                .isEqualTo(102400L);
    }

    @Test
    void shouldPreserveUnknownResourceUtilization() {

        Node saved = persistAndReload(
                createNode("utilization")
        );

        assertThat(saved.getCpuUsagePercent())
                .isNull();

        assertThat(saved.getMemoryUsedMib())
                .isNull();

        assertThat(saved.getDiskFreeMib())
                .isNull();

        assertThat(saved.getRunningWorkloads())
                .isNull();

        assertThat(saved.getLastHeartbeatAt())
                .isNull();

        assertThat(saved.getLastInventoryAt())
                .isNull();

        assertThat(saved.getRemovedAt())
                .isNull();
    }

    @Test
    void shouldPersistAuditTimestamps() {

        Node saved = persistAndReload(
                createNode("timestamps")
        );

        assertThat(saved.getCreatedAt())
                .isEqualTo(TEST_TIME);

        assertThat(saved.getUpdatedAt())
                .isEqualTo(TEST_TIME);

        assertThat(saved.getStatusChangedAt())
                .isEqualTo(TEST_TIME);
    }

    // ========================================================
    // D. Repository lookup tests
    // ========================================================

    @Test
    void shouldFindNodeByName() {

        Node saved = persistAndReload(
                createNode("lookup")
        );

        Node found = nodeRepository
                .findByNodeName(saved.getNodeName())
                .orElseThrow();

        assertThat(found.getId())
                .isEqualTo(saved.getId());
    }

    @Test
    void shouldDetectExistingNodeName() {

        Node saved = persistAndReload(
                createNode("exists")
        );

        assertThat(
                nodeRepository.existsByNodeName(
                        saved.getNodeName()
                )
        ).isTrue();

        assertThat(
                nodeRepository.existsByNodeName(
                        "missing-" + UUID.randomUUID()
                )
        ).isFalse();
    }

    @Test
    void shouldReturnEmptyForUnknownNode() {

        assertThat(
                nodeRepository.findById(UUID.randomUUID())
        ).isEmpty();

        assertThat(
                nodeRepository.findByNodeName(
                        "unknown-" + UUID.randomUUID()
                )
        ).isEmpty();
    }

    // ========================================================
    // E. Pagination and lifecycle queries
    // ========================================================

    @Test
    void shouldRetrievePaginatedNodesByStatus() {

        long initialCount =
                nodeRepository.countByStatus(
                        NodeStatus.REGISTERING
                );

        nodeRepository.saveAndFlush(
                createNode("page-one")
        );

        nodeRepository.saveAndFlush(
                createNode("page-two")
        );

        nodeRepository.saveAndFlush(
                createNode("page-three")
        );

        PageRequest pageable = PageRequest.of(
                0,
                2,
                Sort.by("id").ascending()
        );

        Page<Node> page = nodeRepository.findByStatus(
                NodeStatus.REGISTERING,
                pageable
        );

        assertThat(page.getContent())
                .hasSize(2);

        assertThat(page.getTotalElements())
                .isEqualTo(initialCount + 3);

        assertThat(page.hasNext())
                .isTrue();

        assertThat(page.getContent())
                .allMatch(node ->
                        node.getStatus()
                                == NodeStatus.REGISTERING
                );
    }

    @Test
    void shouldCountNodesByStatus() {

        long initialCount =
                nodeRepository.countByStatus(
                        NodeStatus.REGISTERING
                );

        Node first = nodeRepository.saveAndFlush(
                createNode("count-one")
        );

        Node second = nodeRepository.saveAndFlush(
                createNode("count-two")
        );

        assertThat(
                nodeRepository.countByStatus(
                        NodeStatus.REGISTERING
                )
        ).isEqualTo(initialCount + 2);

        assertThat(
                nodeRepository.findAllByStatus(
                        NodeStatus.REGISTERING
                )
        )
                .extracting(Node::getId)
                .contains(first.getId(), second.getId());

        assertThat(
                nodeRepository.findByStatusNot(
                        NodeStatus.REGISTERING,
                        PageRequest.of(0, 20)
                ).getContent()
        )
                .extracting(Node::getId)
                .doesNotContain(
                        first.getId(),
                        second.getId()
                );
    }

    @Test
    void shouldExcludeRegisteringNodesFromScheduler() {

        Node saved = persistAndReload(
                createNode("scheduler")
        );

        List<Node> candidates =
                nodeRepository
                        .findAllByStatusAndReconciliationRequiredFalse(
                                NodeStatus.READY
                        );

        assertThat(candidates)
                .extracting(Node::getId)
                .doesNotContain(saved.getId());

        assertThat(candidates)
                .allMatch(node ->
                        node.getStatus() == NodeStatus.READY
                                && !node.isReconciliationRequired()
                );
    }

    // ========================================================
    // F. Health monitoring queries
    // ========================================================

    @Test
    void shouldFindOverdueNodesWithoutHeartbeat() {

        Node saved = persistAndReload(
                createNode("overdue")
        );

        List<NodeStatus> statuses = List.of(
                NodeStatus.REGISTERING
        );

        List<Node> overdue =
                nodeRepository.findHeartbeatOverdueNodes(
                        statuses,
                        TEST_TIME.plusSeconds(31),
                        PageRequest.of(0, 1000)
                );

        assertThat(overdue)
                .extracting(Node::getId)
                .contains(saved.getId());

        List<Node> notYetOverdue =
                nodeRepository.findHeartbeatOverdueNodes(
                        statuses,
                        TEST_TIME,
                        PageRequest.of(0, 1000)
                );

        assertThat(notYetOverdue)
                .extracting(Node::getId)
                .doesNotContain(saved.getId());
    }

    // ========================================================
    // G. Locking query
    // ========================================================

    @Test
    void shouldRetrieveNodeWithPessimisticLock() {

        Node saved = persistAndReload(
                createNode("locking")
        );

        UUID nodeId = saved.getId();

        entityManager.clear();

        Node locked = nodeRepository
                .findByIdForUpdate(nodeId)
                .orElseThrow();

        assertThat(locked.getId())
                .isEqualTo(nodeId);

        assertThat(entityManager.getLockMode(locked))
                .isEqualTo(
                        jakarta.persistence.LockModeType
                                .PESSIMISTIC_WRITE
                );
    }

    // ========================================================
    // H. Heartbeat ordering
    // ========================================================

    @Test
    void shouldValidateHeartbeatEpochAndSequence() {

        Node saved = persistAndReload(
                createNode("heartbeat")
        );

        assertThat(saved.isNewerHeartbeat(1L, 1L))
                .isTrue();

        assertThat(saved.isNewerHeartbeat(1L, 100L))
                .isTrue();

        assertThat(saved.isNewerHeartbeat(1L, 0L))
                .isFalse();

        assertThat(saved.isNewerHeartbeat(1L, -1L))
                .isFalse();

        assertThat(saved.isNewerHeartbeat(0L, 1L))
                .isFalse();

        assertThat(saved.isNewerHeartbeat(2L, 1L))
                .isFalse();
    }
}