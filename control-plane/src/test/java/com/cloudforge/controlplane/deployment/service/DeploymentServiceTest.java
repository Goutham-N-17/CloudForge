package com.cloudforge.controlplane.deployment.service;

import com.cloudforge.common.workload.ImageReference;
import com.cloudforge.common.workload.PortMapping;
import com.cloudforge.common.workload.ResourceLimits;
import com.cloudforge.controlplane.deployment.dto.DeploymentRequest;
import com.cloudforge.controlplane.deployment.dto.DeploymentResult;
import com.cloudforge.controlplane.deployment.exception.IdempotencyConflictException;
import com.cloudforge.controlplane.workload.dto.NodeSelection;
import com.cloudforge.controlplane.workload.exception.PlacementException;
import com.cloudforge.controlplane.workload.exception.PlacementException.Reason;
import com.cloudforge.controlplane.workload.exception.UnschedulableWorkloadException;
import com.cloudforge.controlplane.workload.service.NodeSelector;

import org.hibernate.exception.ConstraintViolationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeploymentServiceTest {

    private static final UUID FIRST = UUID.randomUUID();

    private static final UUID SECOND = UUID.randomUUID();

    private static final DeploymentRequest REQUEST =
            new DeploymentRequest(
                    UUID.randomUUID(),
                    "shop",
                    "web",
                    new ImageReference("nginx:alpine"),
                    new ResourceLimits(250, 64),
                    new PortMapping(18080, 80)
            );

    private static final DeploymentResult RESULT =
            new DeploymentResult(
                    UUID.randomUUID(),
                    UUID.randomUUID(),
                    SECOND,
                    true
            );

    @Mock
    private NodeSelector selector;

    @Mock
    private DeploymentTransaction transaction;

    @Mock
    private DeploymentOperationTransaction operations;

    private DeploymentService service;

    @BeforeEach
    void setUp() {
        service = new DeploymentService(
                selector,
                transaction,
                operations
        );
        lenient().when(transaction.findExisting(REQUEST))
                .thenReturn(Optional.empty());
        lenient().when(selector.select(REQUEST.limits(), 18080))
                .thenReturn(new NodeSelection(
                        List.of(FIRST, SECOND),
                        Map.of(Reason.INSUFFICIENT_CPU, 2L)
                ));
    }

    @Test
    void shouldNotSelectNodeForExistingDeployment() {

        when(transaction.findExisting(REQUEST))
                .thenReturn(Optional.of(RESULT));

        assertSame(RESULT, service.deploy(REQUEST));
        verifyNoInteractions(selector);
    }

    @Test
    void shouldTryNextNodeAfterRejection() {

        when(transaction.deploy(FIRST, REQUEST)).thenThrow(
                new PlacementException(Reason.NODE_NOT_ELIGIBLE)
        );
        when(transaction.deploy(SECOND, REQUEST))
                .thenReturn(RESULT);

        assertSame(RESULT, service.deploy(REQUEST));
    }

    @Test
    void shouldReportEveryRejection() {

        when(transaction.deploy(FIRST, REQUEST)).thenThrow(
                new PlacementException(Reason.INSUFFICIENT_CPU)
        );
        when(transaction.deploy(SECOND, REQUEST)).thenThrow(
                new PlacementException(Reason.PORT_UNAVAILABLE)
        );

        UnschedulableWorkloadException failure = assertThrows(
                UnschedulableWorkloadException.class,
                () -> service.deploy(REQUEST)
        );

        assertEquals(
                Map.of(
                        Reason.INSUFFICIENT_CPU, 3L,
                        Reason.PORT_UNAVAILABLE, 1L
                ),
                failure.getRejections()
        );
    }

    @Test
    void shouldReturnDeploymentCreatedMeanwhileWhenNoNodeIsLeft() {

        // The equal request committed between the lookup and the
        // selection and took the only free port.
        when(transaction.findExisting(REQUEST))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(RESULT));
        when(selector.select(REQUEST.limits(), 18080))
                .thenReturn(new NodeSelection(
                        List.of(),
                        Map.of(Reason.PORT_UNAVAILABLE, 1L)
                ));

        assertSame(RESULT, service.deploy(REQUEST));
        verify(transaction, never()).deploy(FIRST, REQUEST);
        verify(transaction, never()).deploy(SECOND, REQUEST);
    }

    @Test
    void shouldReturnDeploymentCreatedMeanwhileWhenEveryNodeRejects() {

        when(transaction.findExisting(REQUEST))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(RESULT));
        when(transaction.deploy(FIRST, REQUEST)).thenThrow(
                new PlacementException(Reason.PORT_UNAVAILABLE)
        );
        when(transaction.deploy(SECOND, REQUEST)).thenThrow(
                new PlacementException(Reason.INSUFFICIENT_CPU)
        );

        assertSame(RESULT, service.deploy(REQUEST));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "uq_deployments_idempotency_key",
            "uq_commands_idempotency_key"
    })
    void shouldReportKeyUsedForOtherRequest(String constraint) {

        when(transaction.deploy(FIRST, REQUEST))
                .thenThrow(violation(constraint));

        assertThrows(
                IdempotencyConflictException.class,
                () -> service.deploy(REQUEST)
        );
        verify(transaction, never()).deploy(SECOND, REQUEST);
    }

    @Test
    void shouldNotHideOtherDatabaseFailures() {

        DataIntegrityViolationException failure =
                violation("uq_workloads_deployment");
        when(transaction.deploy(FIRST, REQUEST)).thenThrow(failure);

        assertSame(failure, assertThrows(
                DataIntegrityViolationException.class,
                () -> service.deploy(REQUEST)
        ));
        verify(transaction, never()).deploy(SECOND, REQUEST);
    }

    @Test
    void shouldReportKeyUsedForOtherOperation() {

        UUID deploymentId = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        DataIntegrityViolationException failure =
                violation("uq_commands_idempotency_key");

        doThrow(failure).when(operations).stop(deploymentId, key);
        doThrow(failure).when(operations).restart(deploymentId, key);

        assertThrows(
                IdempotencyConflictException.class,
                () -> service.stop(deploymentId, key)
        );
        assertThrows(
                IdempotencyConflictException.class,
                () -> service.restart(deploymentId, key)
        );
    }

    private static DataIntegrityViolationException violation(
            String constraint
    ) {
        return new DataIntegrityViolationException(
                "violation",
                new ConstraintViolationException(
                        "violation",
                        new SQLException("duplicate key", "23505"),
                        constraint
                )
        );
    }
}
