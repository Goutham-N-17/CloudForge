
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;

import com.cloudforge.controlplane.auth.service.EnrollmentTokenService;
import com.cloudforge.controlplane.auth.service.NodeCredentialService;

import com.cloudforge.controlplane.node.dto.NodeHeartbeatRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationRequest;
import com.cloudforge.controlplane.node.dto.NodeRegistrationResponse;

import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;

import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.repository.NodeMetricRepository;

import com.cloudforge.controlplane.security.SecretGenerator;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
                "cloudforge.node.metrics-sample-interval-seconds=60"
})
@ActiveProfiles("test")
@Import(NodeHeartbeatIntegrationTest.ClockConfiguration.class)
class NodeHeartbeatIntegrationTest {

        private static final Instant START_TIME = Instant.parse("2026-12-01T10:00:00Z");

        @Autowired
        private NodeHeartbeatService heartbeatService;

        @Autowired
        private NodeHealthService healthService;

        @Autowired
        private PlatformTransactionManager lifecycleTransactionManager;

        @Autowired
        private NodeRegistrationService registrationService;

        @Autowired
        private EnrollmentTokenService enrollmentTokenService;

        @Autowired
        private NodeCredentialService credentialService;

        @Autowired
        private NodeRepository nodeRepository;

        @Autowired
        private NodeMetricRepository metricRepository;

        @Autowired
        private SecretGenerator secretGenerator;

        @Autowired
        private JdbcTemplate jdbcTemplate;

        @Autowired
        private MutableClock clock;

        private NodeRegistrationResponse registration;

        @TestConfiguration(proxyBeanMethods = false)
        static class ClockConfiguration {

                @Bean
                @Primary
                MutableClock heartbeatTestClock() {

                        return new MutableClock(START_TIME);
                }
        }

        static final class MutableClock extends Clock {

                private final AtomicReference<Instant> time;

                private final ZoneId zone;

                MutableClock(Instant initialTime) {

                        this(
                                        new AtomicReference<>(
                                                        Objects.requireNonNull(initialTime)),
                                        ZoneOffset.UTC);
                }

                private MutableClock(
                                AtomicReference<Instant> time,
                                ZoneId zone) {

                        this.time = time;
                        this.zone = zone;
                }

                void reset(Instant instant) {

                        time.set(Objects.requireNonNull(instant));
                }

                void advanceSeconds(long seconds) {

                        time.updateAndGet(
                                        current -> current.plusSeconds(seconds));
                }

                @Override
                public Instant instant() {

                        return time.get();
                }

                @Override
                public ZoneId getZone() {

                        return zone;
                }

                @Override
                public Clock withZone(ZoneId zone) {

                        return new MutableClock(
                                        time,
                                        Objects.requireNonNull(zone));
                }
        }

        @BeforeEach
        void setUp() {

                verifyTestDatabase();

                cleanDatabase();

                clock.reset(START_TIME);

                registration = registerNode("worker-01");
        }

        @AfterEach
        void tearDown() {

                verifyTestDatabase();

                cleanDatabase();
        }

        private void verifyTestDatabase() {

                String database = jdbcTemplate.queryForObject(
                                "SELECT current_database()",
                                String.class);

                assertEquals(
                                "cloudforge_test",
                                database,
                                "Integration tests require the dedicated test database");
        }

        private void cleanDatabase() {

                jdbcTemplate.update("DELETE FROM node_metrics");
                jdbcTemplate.update("DELETE FROM node_credentials");
                jdbcTemplate.update("DELETE FROM enrollment_tokens");
                jdbcTemplate.update("DELETE FROM nodes");
        }

        private NodeRegistrationResponse registerNode(String name) {

                var token = enrollmentTokenService.issueToken(
                                "Heartbeat integration test",
                                Duration.ofMinutes(15));

                return registrationService.register(
                                new NodeRegistrationRequest(
                                                token.rawToken(),
                                                name,
                                                name + "-host",
                                                "linux",
                                                "amd64",
                                                null,
                                                "0.1.0",
                                                4000,
                                                8192L,
                                                100000L));
        }

        private UUID nodeId() {

                return registration.nodeId();
        }

        private String credential() {

                return registration.credential();
        }

        private NodeHeartbeatRequest request(long sequence) {

                return new NodeHeartbeatRequest(
                                1L,
                                sequence,
                                25.5,
                                2048L,
                                50000L,
                                3);
        }

        private void heartbeat(long sequence) {

                heartbeatService.acceptHeartbeat(
                                nodeId(),
                                credential(),
                                request(sequence));
        }

        private long metricCount() {

                return metricRepository.countByNode_Id(nodeId());
        }

        private Instant credentialLastUsed() {

                return jdbcTemplate.queryForObject(
                                """
                                                SELECT last_used_at
                                                FROM node_credentials
                                                WHERE node_id = ?
                                                  AND revoked_at IS NULL
                                                """,
                                (rs, rowNumber) -> {

                                        OffsetDateTime value = rs.getObject(
                                                        "last_used_at",
                                                        OffsetDateTime.class);

                                        return value == null
                                                        ? null
                                                        : value.toInstant();
                                },
                                nodeId());
        }

        private record DatabaseSnapshot(
                        long sequence,
                        Double cpuUsage,
                        Long memoryUsed,
                        Long diskFree,
                        Integer workloads,
                        Instant heartbeatAt,
                        Instant updatedAt,
                        long version,
                        Instant credentialLastUsed,
                        long metricCount) {
        }

        private DatabaseSnapshot snapshot() {

                var node = nodeRepository.findById(nodeId())
                                .orElseThrow();

                return new DatabaseSnapshot(
                                node.getLastHeartbeatSequence(),
                                node.getCpuUsagePercent(),
                                node.getMemoryUsedMib(),
                                node.getDiskFreeMib(),
                                node.getRunningWorkloads(),
                                node.getLastHeartbeatAt(),
                                node.getUpdatedAt(),
                                node.getVersion(),
                                credentialLastUsed(),
                                metricCount());
        }

        // Successful authenticated heartbeats

        @Test
        void shouldAcceptFirstAuthenticatedHeartbeat() {

                clock.advanceSeconds(10);

                var response = heartbeatService.acceptHeartbeat(
                                nodeId(),
                                credential(),
                                request(1L));

                assertEquals(nodeId(), response.nodeId());
                assertEquals(1L, response.registrationEpoch());
                assertEquals(1L, response.acceptedSequence());

                assertEquals(
                                NodeStatus.READY,
                                response.status());

                assertTrue(response.reconciliationRequired());

                assertEquals(
                                clock.instant(),
                                response.serverTime());

                assertEquals(1L, metricCount());

                assertEquals(
                                clock.instant(),
                                credentialLastUsed());

                var persisted = snapshot();

                assertEquals(1L, persisted.sequence());
                assertEquals(25.5, persisted.cpuUsage());
                assertEquals(2048L, persisted.memoryUsed());
                assertEquals(50000L, persisted.diskFree());
                assertEquals(3, persisted.workloads());
                assertEquals(clock.instant(), persisted.heartbeatAt());
        }

        @Test
        void shouldPersistCompleteHistoricalMetric() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                var metric = metricRepository
                                .findFirstByNode_IdOrderBySampledAtDescIdDesc(
                                                nodeId())
                                .orElseThrow();

                assertEquals(1L, metric.getRegistrationEpoch());
                assertEquals(1L, metric.getHeartbeatSequence());

                assertEquals(25.5, metric.getCpuUsagePercent());

                assertEquals(2048L, metric.getMemoryUsedMib());
                assertEquals(8192L, metric.getMemoryCapacityMib());

                assertEquals(50000L, metric.getDiskFreeMib());
                assertEquals(100000L, metric.getDiskCapacityMib());

                assertEquals(3, metric.getRunningWorkloads());

                assertEquals(
                                4000,
                                metric.getCpuCapacityMillicores());

                assertEquals(
                                clock.instant(),
                                metric.getSampledAt());

                assertEquals(
                                clock.instant(),
                                metric.getCreatedAt());
        }

        @Test
        void shouldPersistLatestStateWithoutNewMetric() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                clock.advanceSeconds(10);

                heartbeatService.acceptHeartbeat(
                                nodeId(),
                                credential(),
                                new NodeHeartbeatRequest(
                                                1L, 2L, 80.0,
                                                4096L, 30000L, 8));

                var persisted = snapshot();

                assertEquals(2L, persisted.sequence());
                assertEquals(80.0, persisted.cpuUsage());
                assertEquals(4096L, persisted.memoryUsed());
                assertEquals(30000L, persisted.diskFree());
                assertEquals(8, persisted.workloads());

                assertEquals(1L, metricCount());

                var metric = metricRepository
                                .findFirstByNode_IdOrderBySampledAtDescIdDesc(
                                                nodeId())
                                .orElseThrow();

                assertEquals(1L, metric.getHeartbeatSequence());
                assertEquals(25.5, metric.getCpuUsagePercent());
        }

        @Test
        void shouldSampleExactlyAtSixtySecondBoundary() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                clock.advanceSeconds(59);

                heartbeat(2L);

                assertEquals(1L, metricCount());

                clock.advanceSeconds(1);

                heartbeat(3L);

                assertEquals(2L, metricCount());

                var latest = metricRepository
                                .findFirstByNode_IdOrderBySampledAtDescIdDesc(
                                                nodeId())
                                .orElseThrow();

                assertEquals(3L, latest.getHeartbeatSequence());

                assertEquals(
                                clock.instant(),
                                latest.getSampledAt());
        }

        @Test
        void shouldSampleAfterLongDisconnectionWithoutBackfill() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                clock.advanceSeconds(600);

                heartbeat(100L);

                assertEquals(2L, metricCount());
                assertEquals(100L, snapshot().sequence());
        }

        @Test
        void shouldThrottleCredentialUsageUpdates() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                Instant firstUsage = credentialLastUsed();

                assertEquals(clock.instant(), firstUsage);

                clock.advanceSeconds(59);

                heartbeat(2L);

                assertEquals(
                                firstUsage,
                                credentialLastUsed());

                clock.advanceSeconds(1);

                heartbeat(3L);

                assertEquals(
                                clock.instant(),
                                credentialLastUsed());
        }

        @Test
        void shouldPersistNullableDiskMeasurement() {

                clock.advanceSeconds(10);

                heartbeatService.acceptHeartbeat(
                                nodeId(),
                                credential(),
                                new NodeHeartbeatRequest(
                                                1L, 1L, 25.5,
                                                2048L, null, 3));

                assertNull(snapshot().diskFree());

                var metric = metricRepository
                                .findFirstByNode_IdOrderBySampledAtDescIdDesc(
                                                nodeId())
                                .orElseThrow();

                assertNull(metric.getDiskFreeMib());

                assertEquals(
                                100000L,
                                metric.getDiskCapacityMib());
        }

        @Test
        void shouldActivateNodeAndPreserveRegistrationMetadata() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                var node = nodeRepository.findById(nodeId())
                                .orElseThrow();

                assertEquals(
                                NodeStatus.READY,
                                node.getStatus());

                assertTrue(node.isReconciliationRequired());
                assertFalse(node.isSchedulable());

                assertEquals(1L, node.getRegistrationEpoch());
                assertEquals(START_TIME, node.getCreatedAt());

                assertEquals(
                                clock.instant(),
                                node.getStatusChangedAt());

                assertEquals(
                                4000,
                                node.getCpuCapacityMillicores());

                assertEquals(
                                8192L,
                                node.getMemoryCapacityMib());

                assertEquals(
                                100000L,
                                node.getDiskCapacityMib());

                assertNull(node.getLastInventoryAt());
        }

        // Authentication failures

        @Test
        void shouldRejectMissingCredential() {

                DatabaseSnapshot before = snapshot();

                var exception = assertThrows(
                                AuthenticationException.class,
                                () -> heartbeatService.acceptHeartbeat(
                                                nodeId(),
                                                null,
                                                request(1L)));

                assertEquals(
                                AuthenticationException.Reason.MISSING_CREDENTIAL,
                                exception.getReason());

                assertEquals(before, snapshot());
        }

        @Test
        void shouldRejectMalformedCredential() {

                DatabaseSnapshot before = snapshot();

                var exception = assertThrows(
                                AuthenticationException.class,
                                () -> heartbeatService.acceptHeartbeat(
                                                nodeId(),
                                                "malformed-credential",
                                                request(1L)));

                assertEquals(
                                AuthenticationException.Reason.MALFORMED_CREDENTIAL,
                                exception.getReason());

                assertEquals(before, snapshot());
        }

        @Test
        void shouldRejectUnknownCredential() {

                DatabaseSnapshot before = snapshot();

                var exception = assertThrows(
                                AuthenticationException.class,
                                () -> heartbeatService.acceptHeartbeat(
                                                nodeId(),
                                                secretGenerator.generateSecret(),
                                                request(1L)));

                assertEquals(
                                AuthenticationException.Reason.INVALID_CREDENTIAL,
                                exception.getReason());

                assertEquals(before, snapshot());
        }

        @Test
        void shouldRejectUnknownNode() {

                DatabaseSnapshot before = snapshot();

                var exception = assertThrows(
                                AuthenticationException.class,
                                () -> heartbeatService.acceptHeartbeat(
                                                UUID.randomUUID(),
                                                credential(),
                                                request(1L)));

                assertEquals(
                                AuthenticationException.Reason.INVALID_CREDENTIAL,
                                exception.getReason());

                assertEquals(before, snapshot());
        }

        @Test
        void shouldRejectCredentialBelongingToAnotherNode() {

                var anotherNode = registerNode("worker-02");

                DatabaseSnapshot before = snapshot();

                var exception = assertThrows(
                                NodeAccessDeniedException.class,
                                () -> heartbeatService.acceptHeartbeat(
                                                nodeId(),
                                                anotherNode.credential(),
                                                request(1L)));

                assertEquals(
                                NodeAccessDeniedException.Reason.NODE_MISMATCH,
                                exception.getReason());

                assertEquals(before, snapshot());

                assertEquals(
                                0L,
                                metricRepository.countByNode_Id(
                                                anotherNode.nodeId()));
        }

        @Test
        void shouldRejectRevokedCredential() {

                clock.advanceSeconds(10);

                credentialService.revokeCredential(
                                nodeId(),
                                "Integration test revocation");

                var exception = assertThrows(
                                AuthenticationException.class,
                                () -> heartbeatService.acceptHeartbeat(
                                                nodeId(),
                                                credential(),
                                                request(1L)));

                assertEquals(
                                AuthenticationException.Reason.INVALID_CREDENTIAL,
                                exception.getReason());

                assertEquals(
                                0L,
                                nodeRepository.findById(nodeId())
                                                .orElseThrow()
                                                .getLastHeartbeatSequence());

                assertEquals(0L, metricCount());
        }

        @Test
        void shouldAcceptRotatedCredentialAndRejectOldCredential() {

                clock.advanceSeconds(10);

                var rotated = credentialService.rotateCredential(
                                nodeId());

                assertThrows(
                                AuthenticationException.class,
                                () -> heartbeatService.acceptHeartbeat(
                                                nodeId(),
                                                credential(),
                                                request(1L)));

                var response = heartbeatService.acceptHeartbeat(
                                nodeId(),
                                rotated.rawCredential(),
                                request(1L));

                assertEquals(1L, response.acceptedSequence());
                assertEquals(1L, metricCount());
        }

        // Rejected heartbeat state preservation

        @Test
        void shouldRollbackCredentialUsageForDuplicateHeartbeat() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                DatabaseSnapshot before = snapshot();

                clock.advanceSeconds(60);

                var exception = assertThrows(
                                NodeHeartbeatException.class,
                                () -> heartbeat(1L));

                assertEquals(
                                NodeHeartbeatException.Reason.STALE_HEARTBEAT,
                                exception.getReason());

                assertEquals(before, snapshot());
        }

        @Test
        void shouldRollbackCredentialUsageForIncorrectEpoch() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                DatabaseSnapshot before = snapshot();

                clock.advanceSeconds(60);

                var exception = assertThrows(
                                NodeHeartbeatException.class,
                                () -> heartbeatService.acceptHeartbeat(
                                                nodeId(),
                                                credential(),
                                                new NodeHeartbeatRequest(
                                                                2L, 2L, 25.5,
                                                                2048L, 50000L, 3)));

                assertEquals(
                                NodeHeartbeatException.Reason.REGISTRATION_EPOCH_MISMATCH,
                                exception.getReason());

                assertEquals(before, snapshot());
        }

        @Test
        void shouldRollbackCredentialUsageForInvalidResources() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                DatabaseSnapshot before = snapshot();

                clock.advanceSeconds(60);

                var exception = assertThrows(
                                NodeHeartbeatException.class,
                                () -> heartbeatService.acceptHeartbeat(
                                                nodeId(),
                                                credential(),
                                                new NodeHeartbeatRequest(
                                                                1L, 2L, 90.0,
                                                                9000L, 30000L, 8)));

                assertEquals(
                                NodeHeartbeatException.Reason.INVALID_RESOURCE_USAGE,
                                exception.getReason());

                assertEquals(before, snapshot());
        }

        @Test
        void shouldAllowRetryAfterRejectedHeartbeat() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                clock.advanceSeconds(60);

                assertThrows(
                                NodeHeartbeatException.class,
                                () -> heartbeatService.acceptHeartbeat(
                                                nodeId(),
                                                credential(),
                                                new NodeHeartbeatRequest(
                                                                1L, 2L, 25.5,
                                                                9000L, 50000L, 3)));

                heartbeat(2L);

                assertEquals(2L, snapshot().sequence());
                assertEquals(2L, metricCount());

                assertEquals(
                                clock.instant(),
                                credentialLastUsed());
        }

        @Test
        void shouldKeepIndependentNodeHeartbeatsSeparate() {

                var anotherNode = registerNode("worker-02");

                clock.advanceSeconds(10);

                heartbeat(1L);

                heartbeatService.acceptHeartbeat(
                                anotherNode.nodeId(),
                                anotherNode.credential(),
                                new NodeHeartbeatRequest(
                                                1L, 5L, 85.0,
                                                4096L, 25000L, 9));

                assertEquals(1L, snapshot().sequence());
                assertEquals(25.5, snapshot().cpuUsage());

                var persisted = nodeRepository
                                .findById(anotherNode.nodeId())
                                .orElseThrow();

                assertEquals(
                                5L,
                                persisted.getLastHeartbeatSequence());

                assertEquals(
                                85.0,
                                persisted.getCpuUsagePercent());

                assertEquals(1L, metricCount());

                assertEquals(
                                1L,
                                metricRepository.countByNode_Id(
                                                anotherNode.nodeId()));
        }

        private void simulateReconciledNode() {

                assertEquals(
                                1,
                                jdbcTemplate.update(
                                                """
                                                                UPDATE nodes
                                                                SET reconciliation_required = false
                                                                WHERE id = ?
                                                                AND status = 'READY'
                                                                """,
                                                nodeId()));
        }

        @Test
        void shouldPreserveStatusTimestampOnRegularHeartbeat() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                Instant activatedAt = clock.instant();

                clock.advanceSeconds(10);

                heartbeat(2L);

                var node = nodeRepository.findById(nodeId())
                                .orElseThrow();

                assertEquals(NodeStatus.READY, node.getStatus());

                assertEquals(
                                activatedAt,
                                node.getStatusChangedAt());

                assertEquals(
                                clock.instant(),
                                node.getLastHeartbeatAt());

                assertEquals(2L, node.getLastHeartbeatSequence());

                assertTrue(node.isReconciliationRequired());
        }

        @Test
        void shouldRecoverSuspectAndPreserveReconciliation() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                simulateReconciledNode();

                clock.advanceSeconds(30);

                jdbcTemplate.update(
                                """
                                                UPDATE nodes
                                                SET status = 'SUSPECT',
                                                    status_changed_at = ?,
                                                    updated_at = ?
                                                WHERE id = ?
                                                """,
                                java.sql.Timestamp.from(clock.instant()),
                                java.sql.Timestamp.from(clock.instant()),
                                nodeId());

                clock.advanceSeconds(5);

                heartbeat(2L);

                var node = nodeRepository.findById(nodeId())
                                .orElseThrow();

                assertEquals(NodeStatus.READY, node.getStatus());

                assertFalse(node.isReconciliationRequired());

                assertTrue(node.isSchedulable());

                assertEquals(
                                clock.instant(),
                                node.getStatusChangedAt());
        }

        @Test
        void shouldRequireReconciliationAfterUnreachableRecovery() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                simulateReconciledNode();

                clock.advanceSeconds(60);

                jdbcTemplate.update(
                                """
                                                UPDATE nodes
                                                SET status = 'UNREACHABLE',
                                                    reconciliation_required = true,
                                                    status_changed_at = ?,
                                                    updated_at = ?
                                                WHERE id = ?
                                                """,
                                java.sql.Timestamp.from(clock.instant()),
                                java.sql.Timestamp.from(clock.instant()),
                                nodeId());

                clock.advanceSeconds(10);

                heartbeat(2L);

                var node = nodeRepository.findById(nodeId())
                                .orElseThrow();

                assertEquals(NodeStatus.READY, node.getStatus());

                assertTrue(node.isReconciliationRequired());

                assertFalse(node.isSchedulable());

                assertEquals(
                                clock.instant(),
                                node.getStatusChangedAt());
        }

        @Test
        void shouldPreserveReconciliationBeforeUnreachableTimeout() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                simulateReconciledNode();

                Instant activatedAt = clock.instant();

                clock.advanceSeconds(59);

                heartbeat(2L);

                var node = nodeRepository.findById(nodeId())
                                .orElseThrow();

                assertEquals(NodeStatus.READY, node.getStatus());

                assertFalse(node.isReconciliationRequired());

                assertTrue(node.isSchedulable());

                assertEquals(
                                activatedAt,
                                node.getStatusChangedAt());
        }

        @Test
        void shouldRequireReconciliationAtExactUnreachableTimeout() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                simulateReconciledNode();

                clock.advanceSeconds(60);

                heartbeat(2L);

                var node = nodeRepository.findById(nodeId())
                                .orElseThrow();

                assertEquals(NodeStatus.READY, node.getStatus());

                assertTrue(node.isReconciliationRequired());

                assertFalse(node.isSchedulable());

                assertEquals(
                                clock.instant(),
                                node.getStatusChangedAt());

                assertEquals(2L, node.getLastHeartbeatSequence());
        }

        @Test
        void shouldProtectSuspectRecoveryWhenMonitorIsDelayed() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                simulateReconciledNode();

                clock.advanceSeconds(30);

                jdbcTemplate.update(
                                """
                                                UPDATE nodes
                                                SET status = 'SUSPECT',
                                                    status_changed_at = ?,
                                                    updated_at = ?
                                                WHERE id = ?
                                                """,
                                java.sql.Timestamp.from(clock.instant()),
                                java.sql.Timestamp.from(clock.instant()),
                                nodeId());

                clock.advanceSeconds(35);

                heartbeat(2L);

                var node = nodeRepository.findById(nodeId())
                                .orElseThrow();

                assertEquals(NodeStatus.READY, node.getStatus());

                assertTrue(node.isReconciliationRequired());

                assertFalse(node.isSchedulable());
        }

        @Test
        void shouldPreserveDrainingStatusDuringHeartbeat() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                simulateReconciledNode();

                clock.advanceSeconds(5);

                Instant drainingAt = clock.instant();

                jdbcTemplate.update(
                                """
                                                UPDATE nodes
                                                SET status = 'DRAINING',
                                                    status_changed_at = ?,
                                                    updated_at = ?
                                                WHERE id = ?
                                                """,
                                java.sql.Timestamp.from(drainingAt),
                                java.sql.Timestamp.from(drainingAt),
                                nodeId());

                clock.advanceSeconds(70);

                heartbeat(2L);

                var node = nodeRepository.findById(nodeId())
                                .orElseThrow();

                assertEquals(NodeStatus.DRAINING, node.getStatus());

                assertEquals(
                                drainingAt,
                                node.getStatusChangedAt());

                assertEquals(
                                clock.instant(),
                                node.getLastHeartbeatAt());

                assertFalse(node.isReconciliationRequired());

                assertFalse(node.isSchedulable());

                assertEquals(2L, node.getLastHeartbeatSequence());
        }

        @Test
        void shouldRejectStaleHeartbeatWithoutLifecycleMutation() {

                clock.advanceSeconds(10);

                heartbeat(1L);

                simulateReconciledNode();

                var before = jdbcTemplate.queryForMap(
                                "SELECT * FROM nodes WHERE id = ?",
                                nodeId());

                clock.advanceSeconds(65);

                NodeHeartbeatException exception = assertThrows(
                                NodeHeartbeatException.class,
                                () -> heartbeat(1L));

                assertEquals(
                                NodeHeartbeatException.Reason.STALE_HEARTBEAT,
                                exception.getReason());

                var after = jdbcTemplate.queryForMap(
                                "SELECT * FROM nodes WHERE id = ?",
                                nodeId());

                assertEquals(before, after);
        }

        private void lockLifecycleNode() {

                jdbcTemplate.queryForObject(
                                """
                                                SELECT id
                                                FROM nodes
                                                WHERE id = ?
                                                FOR UPDATE
                                                """,
                                java.util.UUID.class,
                                nodeId());
        }

        private void awaitLifecycleLatch(
                        CountDownLatch latch) {

                try {

                        assertTrue(
                                        latch.await(
                                                        10,
                                                        TimeUnit.SECONDS),
                                        "Timed out waiting for concurrent operation");

                } catch (InterruptedException exception) {

                        Thread.currentThread().interrupt();

                        throw new IllegalStateException(
                                        "Concurrent test interrupted",
                                        exception);
                }
        }

        @Test
        void shouldPreserveFreshHeartbeatDuringConcurrentHealthEvaluation()
                        throws Exception {

                clock.advanceSeconds(10);

                heartbeat(1L);

                simulateReconciledNode();

                clock.advanceSeconds(35);

                var transaction = new TransactionTemplate(
                                lifecycleTransactionManager);

                var executor = Executors.newFixedThreadPool(2);

                CountDownLatch heartbeatWritten = new CountDownLatch(1);

                CountDownLatch releaseHeartbeat = new CountDownLatch(1);

                CountDownLatch monitorStarted = new CountDownLatch(1);

                try {

                        var heartbeatFuture = executor.submit(() -> {

                                transaction.executeWithoutResult(tx -> {

                                        lockLifecycleNode();

                                        heartbeat(2L);

                                        heartbeatWritten.countDown();

                                        awaitLifecycleLatch(
                                                        releaseHeartbeat);
                                });
                        });

                        awaitLifecycleLatch(
                                        heartbeatWritten);

                        Future<NodeHealthService.EvaluationResult> monitorFuture = executor.submit(() -> {

                                monitorStarted.countDown();

                                return healthService.evaluateNode(
                                                nodeId());
                        });

                        awaitLifecycleLatch(
                                        monitorStarted);

                        assertThrows(
                                        TimeoutException.class,

                                        () -> monitorFuture.get(
                                                        250,
                                                        TimeUnit.MILLISECONDS));

                        releaseHeartbeat.countDown();

                        heartbeatFuture.get(
                                        10,
                                        TimeUnit.SECONDS);

                        assertEquals(
                                        NodeHealthService.EvaluationResult.UNCHANGED,

                                        monitorFuture.get(
                                                        10,
                                                        TimeUnit.SECONDS));

                        var node = nodeRepository.findById(
                                        nodeId()).orElseThrow();

                        assertEquals(
                                        NodeStatus.READY,
                                        node.getStatus());

                        assertEquals(
                                        2L,
                                        node.getLastHeartbeatSequence());

                        assertEquals(
                                        clock.instant(),
                                        node.getLastHeartbeatAt());

                        assertFalse(
                                        node.isReconciliationRequired());

                        assertTrue(
                                        node.isSchedulable());

                } finally {

                        releaseHeartbeat.countDown();

                        executor.shutdownNow();

                        assertTrue(
                                        executor.awaitTermination(
                                                        15,
                                                        TimeUnit.SECONDS));
                }
        }

        @Test
        void shouldRecoverSafelyAfterConcurrentUnreachableTransition()
                        throws Exception {

                clock.advanceSeconds(10);

                heartbeat(1L);

                simulateReconciledNode();

                clock.advanceSeconds(60);

                var transaction = new TransactionTemplate(
                                lifecycleTransactionManager);

                var executor = Executors.newFixedThreadPool(2);

                CountDownLatch unreachableWritten = new CountDownLatch(1);

                CountDownLatch releaseMonitor = new CountDownLatch(1);

                CountDownLatch heartbeatStarted = new CountDownLatch(1);

                try {

                        var monitorFuture = executor.submit(() -> {

                                transaction.executeWithoutResult(tx -> {

                                        lockLifecycleNode();

                                        var node = nodeRepository.findById(
                                                        nodeId()).orElseThrow();

                                        node.markUnreachable(
                                                        clock.instant());

                                        nodeRepository.flush();

                                        unreachableWritten.countDown();

                                        awaitLifecycleLatch(
                                                        releaseMonitor);
                                });
                        });

                        awaitLifecycleLatch(
                                        unreachableWritten);

                        var heartbeatFuture = executor.submit(() -> {

                                heartbeatStarted.countDown();

                                heartbeat(2L);
                        });

                        awaitLifecycleLatch(
                                        heartbeatStarted);

                        assertThrows(
                                        TimeoutException.class,

                                        () -> heartbeatFuture.get(
                                                        250,
                                                        TimeUnit.MILLISECONDS));

                        releaseMonitor.countDown();

                        monitorFuture.get(
                                        10,
                                        TimeUnit.SECONDS);

                        heartbeatFuture.get(
                                        10,
                                        TimeUnit.SECONDS);

                        var node = nodeRepository.findById(
                                        nodeId()).orElseThrow();

                        assertEquals(
                                        NodeStatus.READY,
                                        node.getStatus());

                        assertEquals(
                                        2L,
                                        node.getLastHeartbeatSequence());

                        assertEquals(
                                        clock.instant(),
                                        node.getLastHeartbeatAt());

                        assertTrue(
                                        node.isReconciliationRequired());

                        assertFalse(
                                        node.isSchedulable());

                } finally {

                        releaseMonitor.countDown();

                        executor.shutdownNow();

                        assertTrue(
                                        executor.awaitTermination(
                                                        15,
                                                        TimeUnit.SECONDS));
                }
        }

}
