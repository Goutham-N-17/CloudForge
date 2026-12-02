
package com.cloudforge.controlplane.node.service;

import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.auth.exception.AuthenticationException;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;
import com.cloudforge.controlplane.auth.service.NodeAuthenticationService;

import com.cloudforge.controlplane.config.NodeProperties;

import com.cloudforge.controlplane.node.dto.NodeHeartbeatRequest;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.entity.NodeMetric;

import com.cloudforge.controlplane.node.exception.NodeHeartbeatException;

import com.cloudforge.controlplane.node.repository.NodeRepository;
import com.cloudforge.controlplane.node.repository.NodeMetricRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.ArgumentCaptor;

import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NodeHeartbeatServiceTest {

    private static final UUID NODE_ID =
            UUID.fromString(
                    "00000000-0000-0000-0000-000000000001"
            );

    private static final String CREDENTIAL =
            "A".repeat(43);

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-01T10:00:00Z");

    private static final Instant NOW =
            CREATED_AT.plusSeconds(120);

    private NodeRepository nodeRepository;

    private NodeMetricRepository metricRepository;

    private NodeAuthenticationService authenticationService;

    private EntityManager entityManager;

    private ValidatorFactory validatorFactory;

    private Clock clock;

    private NodeProperties properties;

    private NodeHeartbeatService service;

    private Node node;


    @BeforeEach
    void setUp() {

        nodeRepository = mock(NodeRepository.class);

        metricRepository = mock(NodeMetricRepository.class);

        authenticationService =
                mock(NodeAuthenticationService.class);

        entityManager = mock(EntityManager.class);

        validatorFactory =
                Validation.buildDefaultValidatorFactory();

        clock = Clock.fixed(NOW, ZoneOffset.UTC);

        properties = new NodeProperties(10, 30, 60, 60);

        node = createNode();

        service = createService();

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.of(node));

        when(metricRepository
                .findFirstByNode_IdOrderBySampledAtDescIdDesc(
                        NODE_ID
                ))
                .thenReturn(Optional.empty());
    }


    @AfterEach
    void tearDown() {

        validatorFactory.close();
    }


    private NodeHeartbeatService createService() {

        var result = new NodeHeartbeatService(
                nodeRepository,
                metricRepository,
                authenticationService,
                new MetricSamplingPolicy(properties),
                properties,
                validatorFactory.getValidator(),
                clock
        );

        ReflectionTestUtils.setField(
                result,
                "entityManager",
                entityManager
        );

        return result;
    }


    private Node createNode() {

        Node result = new Node(
                "worker-01",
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

        ReflectionTestUtils.setField(
                result, "id", NODE_ID
        );

        return result;
    }


    private NodeHeartbeatRequest request(long sequence) {

        return new NodeHeartbeatRequest(
                1L,
                sequence,
                25.5,
                2048L,
                50000L,
                3
        );
    }


    private NodeMetric previousMetric(
            long epoch,
            Instant timestamp
    ) {

        return new NodeMetric(
                node,
                epoch,
                1L,
                20.0,
                1024L,
                8192L,
                60000L,
                100000L,
                1,
                4000,
                timestamp,
                timestamp
        );
    }


    private void usePreviousMetric(
            long epoch,
            Instant timestamp
    ) {

        when(metricRepository
                .findFirstByNode_IdOrderBySampledAtDescIdDesc(
                        NODE_ID
                ))
                .thenReturn(
                        Optional.of(
                                previousMetric(epoch, timestamp)
                        )
                );
    }


    private void assertInvalidRequest(
            UUID nodeId,
            NodeHeartbeatRequest request
    ) {

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> service.acceptHeartbeat(
                        nodeId,
                        CREDENTIAL,
                        request
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason.INVALID_REQUEST,
                exception.getReason()
        );

        verifyNoInteractions(
                nodeRepository,
                authenticationService,
                metricRepository,
                entityManager
        );

        assertEquals(0L, node.getLastHeartbeatSequence());
    }


    // Successful heartbeat processing

    @Test
    void shouldReturnAcceptedHeartbeatResponse() {

        var response = service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        assertEquals(NODE_ID, response.nodeId());
        assertEquals(1L, response.registrationEpoch());
        assertEquals(1L, response.acceptedSequence());

        assertEquals(
                NodeStatus.REGISTERING,
                response.status()
        );

        assertTrue(response.reconciliationRequired());

        assertEquals(
                10,
                response.heartbeatIntervalSeconds()
        );

        assertEquals(NOW, response.serverTime());
    }


    @Test
    void shouldUpdateLatestNodeState() {

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        assertEquals(1L, node.getLastHeartbeatSequence());
        assertEquals(NOW, node.getLastHeartbeatAt());
        assertEquals(NOW, node.getUpdatedAt());

        assertEquals(25.5, node.getCpuUsagePercent());
        assertEquals(2048L, node.getMemoryUsedMib());
        assertEquals(50000L, node.getDiskFreeMib());
        assertEquals(3, node.getRunningWorkloads());
    }


    @Test
    void shouldAuthenticateUsingSuppliedCredential() {

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        verify(authenticationService)
                .authenticate(NODE_ID, CREDENTIAL);
    }


    @Test
    void shouldAcquirePessimisticWriteLock() {

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        verify(entityManager).refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );
    }


    @Test
    void shouldExecuteDependenciesInCorrectOrder() {

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        var order = inOrder(
                nodeRepository,
                entityManager,
                authenticationService,
                metricRepository
        );

        order.verify(nodeRepository).findById(NODE_ID);

        order.verify(entityManager).refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        order.verify(authenticationService)
                .authenticate(NODE_ID, CREDENTIAL);

        order.verify(metricRepository)
                .findFirstByNode_IdOrderBySampledAtDescIdDesc(
                        NODE_ID
                );

        order.verify(metricRepository)
                .save(any(NodeMetric.class));

        order.verify(entityManager).flush();
    }


    @Test
    void shouldNotExplicitlySaveManagedNode() {

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        verify(nodeRepository, never())
                .save(any(Node.class));

        verify(nodeRepository, never())
                .saveAndFlush(any(Node.class));

        verify(entityManager).flush();
    }


    @Test
    void shouldObtainServerTimeAfterAuthentication() {

        clock = mock(Clock.class);

        when(clock.instant()).thenReturn(NOW);

        service = createService();

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        var order = inOrder(
                entityManager,
                authenticationService,
                clock
        );

        order.verify(entityManager).refresh(
                node,
                LockModeType.PESSIMISTIC_WRITE
        );

        order.verify(authenticationService)
                .authenticate(NODE_ID, CREDENTIAL);

        order.verify(clock).instant();
    }


    @Test
    void shouldTruncateServerTimeToMicroseconds() {

        Instant preciseTime = NOW.plusNanos(123456789);

        clock = Clock.fixed(
                preciseTime,
                ZoneOffset.UTC
        );

        service = createService();

        var response = service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        Instant expected = NOW.plusNanos(123456000);

        assertEquals(expected, response.serverTime());
        assertEquals(expected, node.getLastHeartbeatAt());
    }


    @Test
    void shouldPreserveConfiguredHeartbeatInterval() {

        properties = new NodeProperties(15, 30, 60, 60);

        service = createService();

        var response = service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        assertEquals(
                15,
                response.heartbeatIntervalSeconds()
        );
    }


    // Historical metric sampling

    @Test
    void shouldPersistFirstHistoricalMetric() {

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        verify(metricRepository)
                .save(any(NodeMetric.class));
    }


    @Test
    void shouldCaptureCompleteMetricSnapshot() {

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(1L)
        );

        var captor =
                ArgumentCaptor.forClass(NodeMetric.class);

        verify(metricRepository).save(captor.capture());

        NodeMetric metric = captor.getValue();

        assertSame(node, metric.getNode());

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
                metric.getCpuCapacityMillicores()
        );

        assertEquals(NOW, metric.getSampledAt());
        assertEquals(NOW, metric.getCreatedAt());
    }


    @ParameterizedTest
    @ValueSource(longs = {0, 10, 30, 59})
    void shouldSkipHistoricalMetricBeforeInterval(
            long elapsed
    ) {

        usePreviousMetric(
                1L,
                NOW.minusSeconds(elapsed)
        );

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(2L)
        );

        verify(metricRepository, never())
                .save(any(NodeMetric.class));

        assertEquals(2L, node.getLastHeartbeatSequence());

        assertEquals(NOW, node.getLastHeartbeatAt());

        verify(entityManager).flush();
    }


    @ParameterizedTest
    @ValueSource(longs = {60, 61, 120})
    void shouldPersistMetricWhenIntervalElapsed(
            long elapsed
    ) {

        usePreviousMetric(
                1L,
                NOW.minusSeconds(elapsed)
        );

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(2L)
        );

        verify(metricRepository)
                .save(any(NodeMetric.class));
    }


    @Test
    void shouldRespectCustomSamplingInterval() {

        properties = new NodeProperties(10, 30, 60, 120);

        service = createService();

        usePreviousMetric(
                1L,
                NOW.minusSeconds(60)
        );

        service.acceptHeartbeat(
                NODE_ID, CREDENTIAL, request(2L)
        );

        verify(metricRepository, never())
                .save(any(NodeMetric.class));
    }


    @Test
    void shouldSampleImmediatelyForNewEpoch() {

        ReflectionTestUtils.setField(
                node,
                "registrationEpoch",
                2L
        );

        usePreviousMetric(
                1L,
                NOW.minusSeconds(1)
        );

        service.acceptHeartbeat(
                NODE_ID,
                CREDENTIAL,
                new NodeHeartbeatRequest(
                        2L, 1L, 25.5, 2048L,
                        50000L, 3
                )
        );

        var captor =
                ArgumentCaptor.forClass(NodeMetric.class);

        verify(metricRepository).save(captor.capture());

        assertEquals(
                2L,
                captor.getValue().getRegistrationEpoch()
        );
    }


    @Test
    void shouldPreserveMissingDiskMeasurement() {

        service.acceptHeartbeat(
                NODE_ID,
                CREDENTIAL,
                new NodeHeartbeatRequest(
                        1L, 1L, 25.5,
                        2048L, null, 3
                )
        );

        var captor =
                ArgumentCaptor.forClass(NodeMetric.class);

        verify(metricRepository).save(captor.capture());

        assertNull(node.getDiskFreeMib());

        assertNull(
                captor.getValue().getDiskFreeMib()
        );
    }


    // Request validation

    @Test
    void shouldRejectMissingNodeId() {

        assertInvalidRequest(null, request(1L));
    }


    @Test
    void shouldRejectMissingRequest() {

        assertInvalidRequest(NODE_ID, null);
    }


    @ParameterizedTest
    @ValueSource(longs = {0L, -1L})
    void shouldRejectInvalidSequence(long sequence) {

        assertInvalidRequest(
                NODE_ID,
                request(sequence)
        );
    }


    @ParameterizedTest
    @ValueSource(doubles = {
            -1.0,
            100.01,
            Double.NaN,
            Double.POSITIVE_INFINITY
    })
    void shouldRejectInvalidCpuUsage(double cpuUsage) {

        assertInvalidRequest(
                NODE_ID,
                new NodeHeartbeatRequest(
                        1L, 1L, cpuUsage,
                        2048L, 50000L, 3
                )
        );
    }


    @Test
    void shouldRejectMissingEpoch() {

        assertInvalidRequest(
                NODE_ID,
                new NodeHeartbeatRequest(
                        null, 1L, 25.5,
                        2048L, 50000L, 3
                )
        );
    }


    @Test
    void shouldRejectMissingMemoryUsage() {

        assertInvalidRequest(
                NODE_ID,
                new NodeHeartbeatRequest(
                        1L, 1L, 25.5,
                        null, 50000L, 3
                )
        );
    }


    @Test
    void shouldRejectMissingWorkloadCount() {

        assertInvalidRequest(
                NODE_ID,
                new NodeHeartbeatRequest(
                        1L, 1L, 25.5,
                        2048L, 50000L, null
                )
        );
    }


    // Authentication and node locking

    @Test
    void shouldRejectUnknownNode() {

        when(nodeRepository.findById(NODE_ID))
                .thenReturn(Optional.empty());

        var exception = assertThrows(
                AuthenticationException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        CREDENTIAL,
                        request(1L)
                )
        );

        assertEquals(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,
                exception.getReason()
        );

        verifyNoInteractions(
                authenticationService,
                metricRepository,
                entityManager
        );
    }


    @Test
    void shouldRejectNodeDisappearingBeforeLock() {

        doThrow(new EntityNotFoundException())
                .when(entityManager)
                .refresh(
                        node,
                        LockModeType.PESSIMISTIC_WRITE
                );

        var exception = assertThrows(
                AuthenticationException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        CREDENTIAL,
                        request(1L)
                )
        );

        assertEquals(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL,
                exception.getReason()
        );

        verifyNoInteractions(
                authenticationService,
                metricRepository
        );

        assertEquals(0L, node.getLastHeartbeatSequence());
    }


    @ParameterizedTest
    @NullAndEmptySource
    void shouldPropagateMissingCredentialFailure(
            String credential
    ) {

        var failure = new AuthenticationException(
                AuthenticationException.Reason
                        .MISSING_CREDENTIAL
        );

        doThrow(failure)
                .when(authenticationService)
                .authenticate(NODE_ID, credential);

        var exception = assertThrows(
                AuthenticationException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        credential,
                        request(1L)
                )
        );

        assertSame(failure, exception);

        verifyNoInteractions(metricRepository);

        verify(entityManager, never()).flush();

        assertEquals(0L, node.getLastHeartbeatSequence());
    }


    @Test
    void shouldPropagateInvalidCredentialFailure() {

        var failure = new AuthenticationException(
                AuthenticationException.Reason
                        .INVALID_CREDENTIAL
        );

        doThrow(failure)
                .when(authenticationService)
                .authenticate(NODE_ID, CREDENTIAL);

        var exception = assertThrows(
                AuthenticationException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        CREDENTIAL,
                        request(1L)
                )
        );

        assertSame(failure, exception);

        verifyNoInteractions(metricRepository);

        verify(entityManager, never()).flush();

        assertEquals(0L, node.getLastHeartbeatSequence());
    }


    @Test
    void shouldPropagateNodeAccessDenied() {

        var failure = new NodeAccessDeniedException(
                NodeAccessDeniedException.Reason.NODE_MISMATCH
        );

        doThrow(failure)
                .when(authenticationService)
                .authenticate(NODE_ID, CREDENTIAL);

        var exception = assertThrows(
                NodeAccessDeniedException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        CREDENTIAL,
                        request(1L)
                )
        );

        assertSame(failure, exception);

        verifyNoInteractions(metricRepository);

        verify(entityManager, never()).flush();

        assertEquals(0L, node.getLastHeartbeatSequence());
    }


    // Domain validation failures

    @Test
    void shouldRejectDuplicateHeartbeat() {

        node.acceptHeartbeat(
                1L, 1L, 20.0, 1024L,
                60000L, 1, NOW.minusSeconds(10)
        );

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        CREDENTIAL,
                        request(1L)
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason.STALE_HEARTBEAT,
                exception.getReason()
        );

        verifyNoInteractions(metricRepository);

        verify(entityManager, never()).flush();

        assertEquals(1L, node.getLastHeartbeatSequence());
        assertEquals(20.0, node.getCpuUsagePercent());
    }


    @Test
    void shouldRejectIncorrectRegistrationEpoch() {

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        CREDENTIAL,
                        new NodeHeartbeatRequest(
                                2L, 1L, 25.5,
                                2048L, 50000L, 3
                        )
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason
                        .REGISTRATION_EPOCH_MISMATCH,
                exception.getReason()
        );

        verifyNoInteractions(metricRepository);

        verify(entityManager, never()).flush();

        assertEquals(0L, node.getLastHeartbeatSequence());
    }


    @Test
    void shouldRejectMemoryAboveRegisteredCapacity() {

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        CREDENTIAL,
                        new NodeHeartbeatRequest(
                                1L, 1L, 25.5,
                                9000L, 50000L, 3
                        )
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason
                        .INVALID_RESOURCE_USAGE,
                exception.getReason()
        );

        verifyNoInteractions(metricRepository);

        verify(entityManager, never()).flush();
    }


    @Test
    void shouldRejectBackwardServerTimestamp() {

        clock = Clock.fixed(
                CREATED_AT.minusSeconds(1),
                ZoneOffset.UTC
        );

        service = createService();

        var exception = assertThrows(
                NodeHeartbeatException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        CREDENTIAL,
                        request(1L)
                )
        );

        assertEquals(
                NodeHeartbeatException.Reason.INVALID_TIMESTAMP,
                exception.getReason()
        );

        verifyNoInteractions(metricRepository);

        verify(entityManager, never()).flush();
    }


    // Downstream persistence failures

    @Test
    void shouldPropagateMetricPersistenceFailure() {

        var failure = new IllegalStateException(
                "Simulated metric persistence failure"
        );

        when(metricRepository.save(any(NodeMetric.class)))
                .thenThrow(failure);

        var exception = assertThrows(
                IllegalStateException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        CREDENTIAL,
                        request(1L)
                )
        );

        assertSame(failure, exception);

        verify(entityManager, never()).flush();
    }


    @Test
    void shouldPropagateFlushFailure() {

        var failure = new IllegalStateException(
                "Simulated flush failure"
        );

        doThrow(failure)
                .when(entityManager)
                .flush();

        var exception = assertThrows(
                IllegalStateException.class,
                () -> service.acceptHeartbeat(
                        NODE_ID,
                        CREDENTIAL,
                        request(1L)
                )
        );

        assertSame(failure, exception);

        verify(metricRepository)
                .save(any(NodeMetric.class));

        verify(entityManager).flush();
    }
}
