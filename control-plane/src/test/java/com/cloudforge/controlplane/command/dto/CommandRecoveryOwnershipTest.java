package com.cloudforge.controlplane.command.dto;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandRecoveryOwnershipTest {

    private static final UUID NODE_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440000"
            );

    private static final UUID COMMAND_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440001"
            );

    private static final UUID ATTEMPT_ID =
            UUID.fromString(
                    "550e8400-e29b-41d4-a716-446655440002"
            );

    // ========================================================
    // A. Successful construction
    // ========================================================

    @Test
    void shouldConstructValidOwnership() {

        assertDoesNotThrow(() ->
                new CommandRecoveryOwnership(
                        NODE_ID,
                        COMMAND_ID,
                        ATTEMPT_ID
                )
        );
    }

    @Test
    void shouldPreserveNodeId() {

        assertEquals(
                NODE_ID,
                createOwnership().nodeId()
        );
    }

    @Test
    void shouldPreserveCommandId() {

        assertEquals(
                COMMAND_ID,
                createOwnership().commandId()
        );
    }

    @Test
    void shouldPreserveAttemptId() {

        assertEquals(
                ATTEMPT_ID,
                createOwnership().attemptId()
        );
    }

    // ========================================================
    // B. Required ownership identifiers
    // ========================================================

    @Test
    void shouldRejectNullNodeId() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryOwnership(
                        null,
                        COMMAND_ID,
                        ATTEMPT_ID
                )
        );
    }

    @Test
    void shouldRejectNullCommandId() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryOwnership(
                        NODE_ID,
                        null,
                        ATTEMPT_ID
                )
        );
    }

    @Test
    void shouldRejectNullAttemptId() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryOwnership(
                        NODE_ID,
                        COMMAND_ID,
                        null
                )
        );
    }

    @Test
    void shouldRejectAllNullIdentifiers() {

        assertThrows(
                NullPointerException.class,
                () -> new CommandRecoveryOwnership(
                        null,
                        null,
                        null
                )
        );
    }

    // ========================================================
    // C. Record equality contracts
    // ========================================================

    @Test
    void shouldTreatIdenticalOwnershipAsEqual() {

        assertEquals(
                createOwnership(),
                createOwnership()
        );
    }

    @Test
    void shouldProduceEqualHashCodesForIdenticalOwnership() {

        assertEquals(
                createOwnership().hashCode(),
                createOwnership().hashCode()
        );
    }

    @Test
    void shouldDistinguishDifferentNodeIds() {

        CommandRecoveryOwnership other =
                new CommandRecoveryOwnership(
                        UUID.randomUUID(),
                        COMMAND_ID,
                        ATTEMPT_ID
                );

        assertNotEquals(createOwnership(), other);
    }

    @Test
    void shouldDistinguishDifferentCommandIds() {

        CommandRecoveryOwnership other =
                new CommandRecoveryOwnership(
                        NODE_ID,
                        UUID.randomUUID(),
                        ATTEMPT_ID
                );

        assertNotEquals(createOwnership(), other);
    }

    @Test
    void shouldDistinguishDifferentAttemptIds() {

        CommandRecoveryOwnership other =
                new CommandRecoveryOwnership(
                        NODE_ID,
                        COMMAND_ID,
                        UUID.randomUUID()
                );

        assertNotEquals(createOwnership(), other);
    }

    // ========================================================
    // D. Identifier independence
    // ========================================================

    @Test
    void shouldAllowSameUuidAcrossIndependentEntityTypes() {

        UUID sharedId = UUID.randomUUID();

        CommandRecoveryOwnership ownership =
                new CommandRecoveryOwnership(
                        sharedId,
                        sharedId,
                        sharedId
                );

        assertEquals(sharedId, ownership.nodeId());

        assertEquals(sharedId, ownership.commandId());

        assertEquals(sharedId, ownership.attemptId());
    }

    @Test
    void shouldPreserveIdentifierOrdering() {

        CommandRecoveryOwnership ownership =
                new CommandRecoveryOwnership(
                        ATTEMPT_ID,
                        NODE_ID,
                        COMMAND_ID
                );

        assertEquals(ATTEMPT_ID, ownership.nodeId());

        assertEquals(NODE_ID, ownership.commandId());

        assertEquals(COMMAND_ID, ownership.attemptId());
    }

    // ========================================================
    // E. Fixture helper
    // ========================================================

    private static CommandRecoveryOwnership createOwnership() {

        return new CommandRecoveryOwnership(
                NODE_ID,
                COMMAND_ID,
                ATTEMPT_ID
        );
    }
}