
package com.cloudforge.controlplane.auth.dto;

import com.cloudforge.common.enums.NodeStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class AuthenticatedNodeTest {

    private static final UUID NODE_ID =
            UUID.randomUUID();

    private static final UUID CREDENTIAL_ID =
            UUID.randomUUID();


    @Test
    void shouldCreateAuthenticatedNode() {

        AuthenticatedNode authenticated =
                new AuthenticatedNode(
                        NODE_ID,
                        CREDENTIAL_ID,
                        NodeStatus.READY,
                        1L
                );

        assertEquals(
                NODE_ID,
                authenticated.nodeId()
        );

        assertEquals(
                CREDENTIAL_ID,
                authenticated.credentialId()
        );

        assertEquals(
                NodeStatus.READY,
                authenticated.status()
        );

        assertEquals(
                1L,
                authenticated.registrationEpoch()
        );
    }


    @Test
    void shouldRejectNullNodeId() {

        assertThrows(
                NullPointerException.class,

                () -> new AuthenticatedNode(
                        null,
                        CREDENTIAL_ID,
                        NodeStatus.READY,
                        1L
                )
        );
    }


    @Test
    void shouldRejectNullCredentialId() {

        assertThrows(
                NullPointerException.class,

                () -> new AuthenticatedNode(
                        NODE_ID,
                        null,
                        NodeStatus.READY,
                        1L
                )
        );
    }


    @Test
    void shouldRejectNullNodeStatus() {

        assertThrows(
                NullPointerException.class,

                () -> new AuthenticatedNode(
                        NODE_ID,
                        CREDENTIAL_ID,
                        null,
                        1L
                )
        );
    }


    @ParameterizedTest
    @ValueSource(longs = {
            0L,
            -1L,
            Long.MIN_VALUE
    })
    void shouldRejectInvalidRegistrationEpoch(
            long epoch
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> new AuthenticatedNode(
                        NODE_ID,
                        CREDENTIAL_ID,
                        NodeStatus.READY,
                        epoch
                )
        );
    }


    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "REGISTERING",
                    "READY",
                    "SUSPECT",
                    "UNREACHABLE",
                    "DRAINING"
            }
    )
    void shouldAcceptAuthenticationEligibleStatus(
            NodeStatus status
    ) {

        AuthenticatedNode authenticated =
                new AuthenticatedNode(
                        NODE_ID,
                        CREDENTIAL_ID,
                        status,
                        1L
                );

        assertEquals(
                status,
                authenticated.status()
        );
    }


    @ParameterizedTest
    @EnumSource(
            value = NodeStatus.class,
            names = {
                    "DISABLED",
                    "REMOVED"
            }
    )
    void shouldRejectAuthenticationIneligibleStatus(
            NodeStatus status
    ) {

        assertThrows(
                IllegalArgumentException.class,

                () -> new AuthenticatedNode(
                        NODE_ID,
                        CREDENTIAL_ID,
                        status,
                        1L
                )
        );
    }


    @Test
    void shouldSupportHigherRegistrationEpoch() {

        AuthenticatedNode authenticated =
                new AuthenticatedNode(
                        NODE_ID,
                        CREDENTIAL_ID,
                        NodeStatus.REGISTERING,
                        25L
                );

        assertEquals(
                25L,
                authenticated.registrationEpoch()
        );
    }


    @Test
    void shouldSupportRecordEquality() {

        AuthenticatedNode first =
                new AuthenticatedNode(
                        NODE_ID,
                        CREDENTIAL_ID,
                        NodeStatus.READY,
                        1L
                );

        AuthenticatedNode second =
                new AuthenticatedNode(
                        NODE_ID,
                        CREDENTIAL_ID,
                        NodeStatus.READY,
                        1L
                );

        assertEquals(first, second);

        assertEquals(
                first.hashCode(),
                second.hashCode()
        );
    }


    @Test
    void shouldDistinguishDifferentRegistrationEpochs() {

        AuthenticatedNode first =
                new AuthenticatedNode(
                        NODE_ID,
                        CREDENTIAL_ID,
                        NodeStatus.READY,
                        1L
                );

        AuthenticatedNode second =
                new AuthenticatedNode(
                        NODE_ID,
                        CREDENTIAL_ID,
                        NodeStatus.READY,
                        2L
                );

        assertNotEquals(first, second);
    }


    @Test
    void shouldContainOnlyApprovedIdentityFields() {

        assertTrue(
                AuthenticatedNode.class.isRecord()
        );

        Set<String> componentNames =
                Arrays.stream(
                        AuthenticatedNode.class
                                .getRecordComponents()
                )
                .map(component -> component.getName())
                .collect(Collectors.toSet());

        assertEquals(
                Set.of(
                        "nodeId",
                        "credentialId",
                        "status",
                        "registrationEpoch"
                ),
                componentNames
        );
    }
}
