package com.cloudforge.controlplane.command.service;

import com.cloudforge.common.enums.CommandType;
import com.cloudforge.common.enums.NodeStatus;

import com.cloudforge.controlplane.auth.dto.AuthenticatedNode;
import com.cloudforge.controlplane.auth.exception.NodeAccessDeniedException;

import com.cloudforge.controlplane.command.dto.CommandClaimRequest;
import com.cloudforge.controlplane.command.exception.CommandClaimException;
import com.cloudforge.controlplane.command.exception.CommandCreationException;

import com.cloudforge.controlplane.node.entity.Node;
import com.cloudforge.controlplane.node.service.NodeHealthPolicy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CommandClaimEligibilityPolicyTest {

    // ========================================================
    // A. Test fixtures
    // ========================================================

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID CREDENTIAL_ID =
            UUID.randomUUID();

    private static final Instant NOW =
            Instant.parse("2026-12-11T05:00:00Z");

    private static final long CURRENT_EPOCH = 2L;

    private Node node;

    private CommandNodeEligibilityPolicy delegate;

    private CommandClaimEligibilityPolicy policy;

    @BeforeEach
    void setUp() {

        node = mock(Node.class);

        delegate = mock(
                CommandNodeEligibilityPolicy.class
        );

        policy = new CommandClaimEligibilityPolicy(
                delegate
        );
    }

    private void configureIdentity() {

        when(node.getId())
                .thenReturn(NODE_ID);

        when(node.getRegistrationEpoch())
                .thenReturn(CURRENT_EPOCH);
    }

    private AuthenticatedNode identity(long epoch) {

        return new AuthenticatedNode(
                NODE_ID,
                CREDENTIAL_ID,
                NodeStatus.READY,
                epoch
        );
    }

    private CommandClaimRequest validRequest() {

        return new CommandClaimRequest(
                CURRENT_EPOCH
        );
    }

    // ========================================================
    // B. Dependency validation
    // ========================================================

    @Test
    void shouldRejectMissingEligibilityPolicy() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandClaimEligibilityPolicy(null)
        );
    }

    // ========================================================
    // C. Authenticated identity validation
    // ========================================================

    @Test
    void shouldAcceptMatchingAuthenticatedIdentity() {

        configureIdentity();

        assertDoesNotThrow(
                () -> policy.validateIdentity(
                        node,
                        identity(CURRENT_EPOCH),
                        validRequest()
                )
        );

        verifyNoInteractions(delegate);
    }

    @Test
    void shouldRejectDifferentAuthenticatedNode() {

        when(node.getId())
                .thenReturn(NODE_ID);

        AuthenticatedNode differentIdentity =
                new AuthenticatedNode(
                        UUID.randomUUID(),
                        CREDENTIAL_ID,
                        NodeStatus.READY,
                        CURRENT_EPOCH
                );

        NodeAccessDeniedException exception =
                assertThrows(
                        NodeAccessDeniedException.class,
                        () -> policy.validateIdentity(
                                node,
                                differentIdentity,
                                validRequest()
                        )
                );

        assertEquals(
                NodeAccessDeniedException.Reason.NODE_MISMATCH,
                exception.getReason()
        );

        verify(node, never()).getRegistrationEpoch();

        verifyNoInteractions(delegate);
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            3L,
            Long.MAX_VALUE
    })
    void shouldRejectMismatchedAuthenticatedEpoch(
            long epoch
    ) {

        configureIdentity();

        assertEpochMismatch(
                identity(epoch),
                validRequest()
        );
    }

    @ParameterizedTest
    @ValueSource(longs = {
            1L,
            3L,
            Long.MAX_VALUE
    })
    void shouldRejectMismatchedRequestEpoch(
            long epoch
    ) {

        configureIdentity();

        assertEpochMismatch(
                identity(CURRENT_EPOCH),
                new CommandClaimRequest(epoch)
        );
    }

    @Test
    void shouldRejectMatchingButOutdatedAgentEpochs() {

        configureIdentity();

        assertEpochMismatch(
                identity(1L),
                new CommandClaimRequest(1L)
        );
    }

    private void assertEpochMismatch(
            AuthenticatedNode authenticatedNode,
            CommandClaimRequest request
    ) {

        CommandClaimException exception =
                assertThrows(
                        CommandClaimException.class,
                        () -> policy.validateIdentity(
                                node,
                                authenticatedNode,
                                request
                        )
                );

        assertEquals(
                CommandClaimException.Reason
                        .REGISTRATION_EPOCH_MISMATCH,
                exception.getReason()
        );

        verifyNoInteractions(delegate);
    }

    @Test
    void shouldRejectMissingNode() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateIdentity(
                        null,
                        identity(CURRENT_EPOCH),
                        validRequest()
                )
        );
    }

    @Test
    void shouldRejectMissingAuthenticatedIdentity() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateIdentity(
                        node,
                        null,
                        validRequest()
                )
        );
    }

    @Test
    void shouldRejectMissingRequest() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateIdentity(
                        node,
                        identity(CURRENT_EPOCH),
                        null
                )
        );
    }

    // ========================================================
    // D. Polling and command-specific eligibility
    // ========================================================

    @Test
    void shouldUseNoOpPolicyForPollingEligibility() {

        policy.validatePollingEligibility(
                node,
                NOW
        );

        verify(delegate).validate(
                node,
                CommandType.NO_OP,
                NOW
        );
    }

    @Test
    void shouldDelegateCommandSpecificEligibility() {

        policy.validateCommandEligibility(
                node,
                CommandType.NO_OP,
                NOW
        );

        verify(delegate).validate(
                node,
                CommandType.NO_OP,
                NOW
        );
    }

    @Test
    void shouldRejectMissingPollingNode() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validatePollingEligibility(
                        null,
                        NOW
                )
        );

        verifyNoInteractions(delegate);
    }

    @Test
    void shouldRejectMissingCommandType() {

        assertThrows(
                NullPointerException.class,
                () -> policy.validateCommandEligibility(
                        node,
                        null,
                        NOW
                )
        );

        verifyNoInteractions(delegate);
    }

    // ========================================================
    // E. Exception translation
    // ========================================================

    @ParameterizedTest
    @CsvSource({
            "NODE_NOT_ELIGIBLE, NODE_NOT_ELIGIBLE",
            "NODE_HEARTBEAT_MISSING, NODE_HEARTBEAT_MISSING",
            "NODE_HEARTBEAT_STALE, NODE_HEARTBEAT_STALE",
            "INVALID_SERVER_TIMESTAMP, INVALID_SERVER_TIMESTAMP"
    })
    void shouldTranslateEligibilityFailures(
            CommandCreationException.Reason creationReason,
            CommandClaimException.Reason claimReason
    ) {

        doThrow(
                new CommandCreationException(
                        creationReason
                )
        ).when(delegate).validate(
                node,
                CommandType.NO_OP,
                NOW
        );

        CommandClaimException exception =
                assertThrows(
                        CommandClaimException.class,
                        () -> policy.validateCommandEligibility(
                                node,
                                CommandType.NO_OP,
                                NOW
                        )
                );

        assertEquals(
                claimReason,
                exception.getReason()
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = CommandCreationException.Reason.class,
            names = {
                    "NODE_NOT_FOUND",
                    "IDEMPOTENCY_CONFLICT"
            }
    )
    void shouldPropagateUnexpectedCreationFailures(
            CommandCreationException.Reason reason
    ) {

        CommandCreationException failure =
                new CommandCreationException(reason);

        doThrow(failure)
                .when(delegate)
                .validate(
                        node,
                        CommandType.NO_OP,
                        NOW
                );

        assertSame(
                failure,
                assertThrows(
                        CommandCreationException.class,
                        () -> policy.validatePollingEligibility(
                                node,
                                NOW
                        )
                )
        );
    }

    @Test
    void shouldPropagateUnexpectedInfrastructureFailure() {

        IllegalStateException failure =
                new IllegalStateException(
                        "Unexpected health policy failure"
                );

        doThrow(failure)
                .when(delegate)
                .validate(
                        node,
                        CommandType.NO_OP,
                        NOW
                );

        assertSame(
                failure,
                assertThrows(
                        IllegalStateException.class,
                        () -> policy.validatePollingEligibility(
                                node,
                                NOW
                        )
                )
        );
    }

    // ========================================================
    // F. Real command eligibility policy integration
    // ========================================================

    private CommandClaimEligibilityPolicy realPolicy(
            NodeHealthPolicy healthPolicy
    ) {

        return new CommandClaimEligibilityPolicy(
                new CommandNodeEligibilityPolicy(
                        healthPolicy
                )
        );
    }

    @Test
    void shouldAcceptReadyNodeWithFreshHeartbeat() {

        NodeHealthPolicy healthPolicy =
                mock(NodeHealthPolicy.class);

        when(node.getStatus())
                .thenReturn(NodeStatus.READY);

        when(node.getLastHeartbeatAt())
                .thenReturn(NOW.minusSeconds(5));

        when(healthPolicy.evaluateTimeout(node, NOW))
                .thenReturn(NodeStatus.READY);

        assertDoesNotThrow(
                () -> realPolicy(healthPolicy)
                        .validatePollingEligibility(
                                node,
                                NOW
                        )
        );
    }

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = "READY",
            mode = EnumSource.Mode.EXCLUDE
    )
    void shouldRejectNonReadyNodes(
            NodeStatus status
    ) {

        NodeHealthPolicy healthPolicy =
                mock(NodeHealthPolicy.class);

        when(node.getStatus())
                .thenReturn(status);

        CommandClaimException exception =
                assertThrows(
                        CommandClaimException.class,
                        () -> realPolicy(healthPolicy)
                                .validatePollingEligibility(
                                        node,
                                        NOW
                                )
                );

        assertEquals(
                CommandClaimException.Reason.NODE_NOT_ELIGIBLE,
                exception.getReason()
        );

        verifyNoInteractions(healthPolicy);
    }

    @Test
    void shouldRejectReadyNodeWithoutHeartbeat() {

        NodeHealthPolicy healthPolicy =
                mock(NodeHealthPolicy.class);

        when(node.getStatus())
                .thenReturn(NodeStatus.READY);

        CommandClaimException exception =
                assertThrows(
                        CommandClaimException.class,
                        () -> realPolicy(healthPolicy)
                                .validatePollingEligibility(
                                        node,
                                        NOW
                                )
                );

        assertEquals(
                CommandClaimException.Reason
                        .NODE_HEARTBEAT_MISSING,
                exception.getReason()
        );

        verifyNoInteractions(healthPolicy);
    }

    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "SUSPECT",
                    "UNREACHABLE"
            }
    )
    void shouldRejectStaleHeartbeat(
            NodeStatus evaluatedStatus
    ) {

        NodeHealthPolicy healthPolicy =
                mock(NodeHealthPolicy.class);

        when(node.getStatus())
                .thenReturn(NodeStatus.READY);

        when(node.getLastHeartbeatAt())
                .thenReturn(NOW.minusSeconds(60));

        when(healthPolicy.evaluateTimeout(node, NOW))
                .thenReturn(evaluatedStatus);

        CommandClaimException exception =
                assertThrows(
                        CommandClaimException.class,
                        () -> realPolicy(healthPolicy)
                                .validatePollingEligibility(
                                        node,
                                        NOW
                                )
                );

        assertEquals(
                CommandClaimException.Reason
                        .NODE_HEARTBEAT_STALE,
                exception.getReason()
        );
    }

    @Test
    void shouldPreserveNoOpReconciliationException() {

        NodeHealthPolicy healthPolicy =
                mock(NodeHealthPolicy.class);

        when(node.getStatus())
                .thenReturn(NodeStatus.READY);

        when(node.getLastHeartbeatAt())
                .thenReturn(NOW.minusSeconds(5));

        when(node.isReconciliationRequired())
                .thenReturn(true);

        when(healthPolicy.evaluateTimeout(node, NOW))
                .thenReturn(NodeStatus.READY);

        assertDoesNotThrow(
                () -> realPolicy(healthPolicy)
                        .validateCommandEligibility(
                                node,
                                CommandType.NO_OP,
                                NOW
                        )
        );
    }
}