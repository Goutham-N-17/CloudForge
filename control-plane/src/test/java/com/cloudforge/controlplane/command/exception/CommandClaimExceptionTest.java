package com.cloudforge.controlplane.command.exception;

import com.cloudforge.controlplane.command.exception
        .CommandClaimException.Reason;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class CommandClaimExceptionTest {

    @ParameterizedTest
    @EnumSource(Reason.class)
    void shouldPreserveFailureReason(Reason reason) {

        CommandClaimException exception =
                new CommandClaimException(reason);

        assertSame(
                reason,
                exception.getReason()
        );
    }

    @ParameterizedTest
    @EnumSource(Reason.class)
    void shouldUsePredefinedFailureMessage(
            Reason reason
    ) {

        CommandClaimException exception =
                new CommandClaimException(reason);

        assertEquals(
                reason.getMessage(),
                exception.getMessage()
        );

        assertFalse(
                exception.getMessage().isBlank()
        );
    }

    @ParameterizedTest
    @CsvSource({
            "REGISTRATION_EPOCH_MISMATCH, Node registration epoch does not match",
            "NODE_NOT_ELIGIBLE, Target node is not eligible to claim commands",
            "NODE_HEARTBEAT_MISSING, Target node has no accepted heartbeat",
            "NODE_HEARTBEAT_STALE, Target node heartbeat is stale",
            "INVALID_SERVER_TIMESTAMP, Server timestamp is inconsistent with node state"
    })
    void shouldExposeStableFailureMessages(
            Reason reason,
            String expectedMessage
    ) {

        CommandClaimException exception =
                new CommandClaimException(reason);

        assertEquals(
                expectedMessage,
                exception.getMessage()
        );
    }

    @Test
    void shouldRejectNullReason() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandClaimException(null)
        );
    }

    @Test
    void shouldBeUncheckedException() {

        CommandClaimException exception =
                new CommandClaimException(
                        Reason.NODE_NOT_ELIGIBLE
                );

        assertInstanceOf(
                RuntimeException.class,
                exception
        );
    }

    @Test
    void shouldNotAttachUnnecessaryCause() {

        CommandClaimException exception =
                new CommandClaimException(
                        Reason.NODE_HEARTBEAT_STALE
                );

        assertNull(exception.getCause());
    }

    @Test
    void shouldExposeExactlyFiveFailureReasons() {

        assertEquals(
                5,
                Reason.values().length
        );
    }
}