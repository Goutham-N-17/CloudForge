
package com.cloudforge.controlplane.node.exception;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

class NodeRegistrationExceptionTest {

    @ParameterizedTest
    @EnumSource(NodeRegistrationException.Reason.class)
    void shouldPreserveFailureReason(
            NodeRegistrationException.Reason reason
    ) {

        var exception =
                new NodeRegistrationException(reason);

        assertEquals(
                reason,
                exception.getReason()
        );
    }


    @ParameterizedTest
    @EnumSource(NodeRegistrationException.Reason.class)
    void shouldExposeOnlySafeMessage(
            NodeRegistrationException.Reason reason
    ) {

        var exception =
                new NodeRegistrationException(reason);

        assertEquals(
                reason.getSafeMessage(),
                exception.getMessage()
        );

        assertFalse(
                exception.getMessage().isBlank()
        );
    }


    @Test
    void shouldUseSafeInvalidRequestMessage() {

        var exception =
                new NodeRegistrationException(
                        NodeRegistrationException.Reason
                                .INVALID_REQUEST
                );

        assertEquals(
                "Node registration request is invalid",
                exception.getMessage()
        );
    }


    @Test
    void shouldUseSafeNodeNameConflictMessage() {

        var exception =
                new NodeRegistrationException(
                        NodeRegistrationException.Reason
                                .NODE_NAME_CONFLICT
                );

        assertEquals(
                "A node with this name already exists",
                exception.getMessage()
        );
    }


    @Test
    void shouldRejectMissingFailureReason() {

        assertThrows(
                NullPointerException.class,
                () -> new NodeRegistrationException(null)
        );
    }


    @Test
    void shouldBeAnUncheckedException() {

        var exception =
                new NodeRegistrationException(
                        NodeRegistrationException.Reason
                                .INVALID_REQUEST
                );

        assertInstanceOf(
                RuntimeException.class,
                exception
        );
    }
}
