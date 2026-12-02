
package com.cloudforge.controlplane.node.entity;

import com.cloudforge.common.enums.NodeStatus;
import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;
import com.cloudforge.controlplane.node.repository.NodeRepository;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class NodeHeartbeatPersistenceTest {

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-01T10:00:00Z");

    private static final Instant HEARTBEAT_AT =
            CREATED_AT.plusSeconds(10);

    @Autowired
    private NodeRepository nodeRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private EntityManager entityManager;

    private TransactionTemplate transaction;

    private UUID nodeId;


    @BeforeEach
    void setUp() {

        verifyTestDatabase();

        cleanDatabase();

        transaction = new TransactionTemplate(
                transactionManager
        );

        Node node = new Node(
                "heartbeat-worker",
                "worker-host",
                "linux",
                "amd64",
                null,
                "0.1.0",
                4000,
                8192L,
                100000L,
                CREATED_AT
        );

        nodeId = nodeRepository.saveAndFlush(node).getId();

        assertNotNull(nodeId);
    }


    @AfterEach
    void tearDown() {

        verifyTestDatabase();

        cleanDatabase();
    }


    private void verifyTestDatabase() {

        String database = jdbcTemplate.queryForObject(
                "SELECT current_database()",
                String.class
        );

        assertEquals(
                "cloudforge_test",
                database,
                "Tests must never modify the development database"
        );
    }


    private void cleanDatabase() {

        jdbcTemplate.update("DELETE FROM node_metrics");
        jdbcTemplate.update("DELETE FROM node_credentials");
        jdbcTemplate.update("DELETE FROM enrollment_tokens");
        jdbcTemplate.update("DELETE FROM nodes");
    }


    private Node loadNode() {

        return nodeRepository.findById(nodeId)
                .orElseThrow();
    }


    private void heartbeat(
            long epoch,
            long sequence,
            double cpuUsage,
            long memoryUsed,
            Long diskFree,
            int workloads,
            Instant timestamp
    ) {

        transaction.executeWithoutResult(status -> {

            Node node = loadNode();

            node.acceptHeartbeat(
                    epoch,
                    sequence,
                    cpuUsage,
                    memoryUsed,
                    diskFree,
                    workloads,
                    timestamp
            );

            // Hibernate persists the changes automatically.
            // No explicit repository.save() is required.
        });
    }


    private void firstHeartbeat() {

        heartbeat(
                1L,
                1L,
                25.5,
                2048L,
                50000L,
                3,
                HEARTBEAT_AT
        );
    }


    private record DatabaseSnapshot(
            Double cpuUsage,
            Long memoryUsed,
            Long diskFree,
            Integer workloads,
            long sequence,
            Instant heartbeatAt,
            Instant updatedAt,
            String status,
            boolean reconciliationRequired,
            long epoch,
            long version
    ) {}


    private DatabaseSnapshot readDatabaseState() {

        return jdbcTemplate.queryForObject(
                """
                SELECT
                    cpu_usage_percent,
                    memory_used_mib,
                    disk_free_mib,
                    running_workloads,
                    last_heartbeat_sequence,
                    last_heartbeat_at,
                    updated_at,
                    status,
                    reconciliation_required,
                    registration_epoch,
                    version
                FROM nodes
                WHERE id = ?
                """,
                (rs, rowNumber) -> {

                    OffsetDateTime heartbeatAt =
                            rs.getObject(
                                    "last_heartbeat_at",
                                    OffsetDateTime.class
                            );

                    return new DatabaseSnapshot(
                            rs.getObject(
                                    "cpu_usage_percent",
                                    Double.class
                            ),
                            rs.getObject(
                                    "memory_used_mib",
                                    Long.class
                            ),
                            rs.getObject(
                                    "disk_free_mib",
                                    Long.class
                            ),
                            rs.getObject(
                                    "running_workloads",
                                    Integer.class
                            ),
                            rs.getLong(
                                    "last_heartbeat_sequence"
                            ),
                            heartbeatAt == null
                                    ? null
                                    : heartbeatAt.toInstant(),
                            rs.getObject(
                                    "updated_at",
                                    OffsetDateTime.class
                            ).toInstant(),
                            rs.getString("status"),
                            rs.getBoolean(
                                    "reconciliation_required"
                            ),
                            rs.getLong("registration_epoch"),
                            rs.getLong("version")
                    );
                },
                nodeId
        );
    }


    @Test
    void shouldPersistFirstHeartbeat() {

        firstHeartbeat();

        DatabaseSnapshot state = readDatabaseState();

        assertEquals(25.5, state.cpuUsage());
        assertEquals(2048L, state.memoryUsed());
        assertEquals(50000L, state.diskFree());
        assertEquals(3, state.workloads());

        assertEquals(1L, state.sequence());
        assertEquals(HEARTBEAT_AT, state.heartbeatAt());
        assertEquals(HEARTBEAT_AT, state.updatedAt());
    }


    @Test
    void shouldPersistLatestHeartbeatValues() {

        firstHeartbeat();

        Instant secondTimestamp =
                HEARTBEAT_AT.plusSeconds(10);

        heartbeat(
                1L, 2L, 80.0, 4096L,
                30000L, 7, secondTimestamp
        );

        DatabaseSnapshot state = readDatabaseState();

        assertEquals(80.0, state.cpuUsage());
        assertEquals(4096L, state.memoryUsed());
        assertEquals(30000L, state.diskFree());
        assertEquals(7, state.workloads());

        assertEquals(2L, state.sequence());
        assertEquals(secondTimestamp, state.heartbeatAt());
        assertEquals(secondTimestamp, state.updatedAt());
    }


    @Test
    void shouldPersistSequenceGaps() {

        firstHeartbeat();

        heartbeat(
                1L, 100L, 30.0, 2048L,
                40000L, 2,
                HEARTBEAT_AT.plusSeconds(10)
        );

        assertEquals(
                100L,
                readDatabaseState().sequence()
        );
    }


    @Test
    void shouldRejectDuplicateWithoutDatabaseChanges() {

        firstHeartbeat();

        DatabaseSnapshot before = readDatabaseState();

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> heartbeat(
                        1L, 1L, 99.0, 4096L,
                        10000L, 10,
                        HEARTBEAT_AT.plusSeconds(10)
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason.STALE_HEARTBEAT,
                exception.getReason()
        );

        assertEquals(before, readDatabaseState());
    }


    @Test
    void shouldRejectOlderSequenceWithoutDatabaseChanges() {

        heartbeat(
                1L, 5L, 25.5, 2048L,
                50000L, 3, HEARTBEAT_AT
        );

        DatabaseSnapshot before = readDatabaseState();

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> heartbeat(
                        1L, 4L, 90.0, 4096L,
                        20000L, 8,
                        HEARTBEAT_AT.plusSeconds(10)
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason.STALE_HEARTBEAT,
                exception.getReason()
        );

        assertEquals(before, readDatabaseState());
    }


    @Test
    void shouldRejectIncorrectEpochWithoutDatabaseChanges() {

        firstHeartbeat();

        DatabaseSnapshot before = readDatabaseState();

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> heartbeat(
                        2L, 2L, 90.0, 4096L,
                        20000L, 8,
                        HEARTBEAT_AT.plusSeconds(10)
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason
                        .REGISTRATION_EPOCH_MISMATCH,
                exception.getReason()
        );

        assertEquals(before, readDatabaseState());
    }


    @Test
    void shouldRejectInvalidResourcesWithoutDatabaseChanges() {

        firstHeartbeat();

        DatabaseSnapshot before = readDatabaseState();

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> heartbeat(
                        1L, 2L, 90.0, 9000L,
                        20000L, 8,
                        HEARTBEAT_AT.plusSeconds(10)
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason
                        .INVALID_RESOURCE_USAGE,
                exception.getReason()
        );

        assertEquals(before, readDatabaseState());
    }


    @Test
    void shouldRollbackFlushedHeartbeatChanges() {

        firstHeartbeat();

        DatabaseSnapshot before = readDatabaseState();

        transaction.executeWithoutResult(status -> {

            Node node = loadNode();

            node.acceptHeartbeat(
                    1L, 2L, 95.0, 7000L,
                    10000L, 12,
                    HEARTBEAT_AT.plusSeconds(10)
            );

            entityManager.flush();

            DatabaseSnapshot uncommitted =
                    readDatabaseState();

            assertEquals(2L, uncommitted.sequence());
            assertEquals(95.0, uncommitted.cpuUsage());

            status.setRollbackOnly();
        });

        assertEquals(before, readDatabaseState());
    }


    @Test
    void shouldPersistNullDiskMeasurement() {

        firstHeartbeat();

        heartbeat(
                1L, 2L, 30.0, 4096L,
                null, 4,
                HEARTBEAT_AT.plusSeconds(10)
        );

        assertNull(readDatabaseState().diskFree());

        assertEquals(
                100000L,
                loadNode().getDiskCapacityMib()
        );
    }


    @Test
    void shouldIncrementOptimisticLockVersion() {

        long initialVersion =
                readDatabaseState().version();

        firstHeartbeat();

        assertEquals(
                initialVersion + 1L,
                readDatabaseState().version()
        );

        heartbeat(
                1L, 2L, 50.0, 4096L,
                40000L, 4,
                HEARTBEAT_AT.plusSeconds(10)
        );

        assertEquals(
                initialVersion + 2L,
                readDatabaseState().version()
        );
    }


    @Test
    void shouldPreserveLifecycleStateAndCapacities() {

        firstHeartbeat();

        Node persisted = loadNode();

        assertEquals(
                NodeStatus.REGISTERING,
                persisted.getStatus()
        );

        assertTrue(persisted.isReconciliationRequired());
        assertFalse(persisted.isSchedulable());

        assertEquals(1L, persisted.getRegistrationEpoch());

        assertEquals(
                CREATED_AT,
                persisted.getCreatedAt()
        );

        assertEquals(
                CREATED_AT,
                persisted.getStatusChangedAt()
        );

        assertNull(persisted.getLastInventoryAt());

        assertEquals(
                4000,
                persisted.getCpuCapacityMillicores()
        );

        assertEquals(
                8192L,
                persisted.getMemoryCapacityMib()
        );

        assertEquals(
                100000L,
                persisted.getDiskCapacityMib()
        );
    }


    @Test
    void shouldPersistThroughJpaDirtyChecking() {

        transaction.executeWithoutResult(status -> {

            Node managedNode = loadNode();

            assertTrue(
                    entityManager.contains(managedNode)
            );

            managedNode.acceptHeartbeat(
                    1L, 1L, 45.5, 3072L,
                    45000L, 6, HEARTBEAT_AT
            );

            // No explicit save or flush.
        });

        DatabaseSnapshot state = readDatabaseState();

        assertEquals(1L, state.sequence());
        assertEquals(45.5, state.cpuUsage());
        assertEquals(3072L, state.memoryUsed());
        assertEquals(45000L, state.diskFree());
        assertEquals(6, state.workloads());
    }


    @Test
    void shouldNotCreateHistoricalMetricsAtEntityLayer() {

        firstHeartbeat();

        Long metricCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM node_metrics WHERE node_id = ?",
                Long.class,
                nodeId
        );

        assertEquals(0L, metricCount);
    }


    @Test
    void shouldAllowRetryAfterTransactionRollback() {

        transaction.executeWithoutResult(status -> {

            Node node = loadNode();

            node.acceptHeartbeat(
                    1L, 1L, 90.0, 4096L,
                    40000L, 5, HEARTBEAT_AT
            );

            entityManager.flush();

            status.setRollbackOnly();
        });

        assertEquals(
                0L,
                readDatabaseState().sequence()
        );

        firstHeartbeat();

        assertEquals(
                1L,
                readDatabaseState().sequence()
        );

        assertEquals(
                25.5,
                readDatabaseState().cpuUsage()
        );
    }
}
