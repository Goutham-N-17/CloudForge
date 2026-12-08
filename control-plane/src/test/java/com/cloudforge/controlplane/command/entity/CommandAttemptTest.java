package com.cloudforge.controlplane.command.entity;

import com.cloudforge.common.enums.CommandAttemptStatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.NullSource;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CommandAttemptTest {

    private static final Instant NOW =
            Instant.parse("2026-12-08T07:00:00.123456Z");

    private static final UUID ATTEMPT_ID =
            UUID.randomUUID();

    private static final UUID COMMAND_ID =
            UUID.randomUUID();

    private static final String VALID_HASH =
            "a".repeat(64);

    private CommandAttempt create(
            int attemptNumber,
            long registrationEpoch,
            String hash,
            Instant claimedAt,
            Instant leaseExpiresAt
    ) {

        return CommandAttempt.createClaimed(
                ATTEMPT_ID,
                COMMAND_ID,
                attemptNumber,
                registrationEpoch,
                hash,
                claimedAt,
                leaseExpiresAt
        );
    }

    private CommandAttempt validAttempt() {

        return create(
                1, 1, VALID_HASH,
                NOW, NOW.plusSeconds(30)
        );
    }

    // A. Initial state

    @Test
    void shouldCreateClaimedAttempt() {

        CommandAttempt attempt = validAttempt();

        assertAll(
                () -> assertEquals(
                        ATTEMPT_ID, attempt.getId()
                ),
                () -> assertEquals(
                        COMMAND_ID, attempt.getCommandId()
                ),
                () -> assertEquals(
                        1, attempt.getAttemptNumber()
                ),
                () -> assertEquals(
                        1, attempt.getRegistrationEpoch()
                ),
                () -> assertEquals(
                        VALID_HASH, attempt.getLeaseTokenHash()
                ),
                () -> assertEquals(
                        CommandAttemptStatus.CLAIMED,
                        attempt.getStatus()
                ),
                () -> assertEquals(
                        0, attempt.getVersion()
                ),
                () -> assertEquals(
                        NOW, attempt.getUpdatedAt()
                ),
                () -> assertNull(attempt.getFinishedAt()),
                () -> assertNull(attempt.getResult()),
                () -> assertNull(attempt.getErrorCode()),
                () -> assertNull(attempt.getErrorMessage()),
                () -> assertTrue(attempt.isActive()),
                () -> assertFalse(attempt.isTerminal())
        );
    }

    // B. Attempt number validation

    @ParameterizedTest
    @ValueSource(ints = {-1, 0, 11})
    void shouldRejectInvalidAttemptNumber(int number) {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        number, 1, VALID_HASH,
                        NOW, NOW.plusSeconds(30)
                )
        );
    }

    @Test
    void shouldAcceptMaximumAttemptNumber() {

        assertEquals(
                10,
                create(
                        10, 1, VALID_HASH,
                        NOW, NOW.plusSeconds(30)
                ).getAttemptNumber()
        );
    }

    // C. Registration epoch validation

    @ParameterizedTest
    @ValueSource(longs = {-1, 0})
    void shouldRejectInvalidRegistrationEpoch(long epoch) {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        1, epoch, VALID_HASH,
                        NOW, NOW.plusSeconds(30)
                )
        );
    }

    @Test
    void shouldMatchRegistrationEpoch() {

        CommandAttempt attempt = validAttempt();

        assertTrue(attempt.matchesRegistrationEpoch(1));

        assertFalse(attempt.matchesRegistrationEpoch(2));

        assertFalse(attempt.matchesRegistrationEpoch(0));
    }

    // D. Lease hash validation

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "invalid", "abc123"})
    void shouldRejectInvalidLeaseHash(String hash) {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        1, 1, hash,
                        NOW, NOW.plusSeconds(30)
                )
        );
    }

    @Test
    void shouldRejectUppercaseLeaseHash() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        1, 1, "A".repeat(64),
                        NOW, NOW.plusSeconds(30)
                )
        );
    }

    @Test
    void shouldRejectNonHexadecimalLeaseHash() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        1, 1, "g".repeat(64),
                        NOW, NOW.plusSeconds(30)
                )
        );
    }

    @ParameterizedTest
    @ValueSource(ints = {63, 65})
    void shouldRejectIncorrectHashLength(int length) {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        1, 1, "a".repeat(length),
                        NOW, NOW.plusSeconds(30)
                )
        );
    }

    // E. Lease timestamp validation

    @Test
    void shouldRejectLeaseExpiryBeforeClaim() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        1, 1, VALID_HASH,
                        NOW, NOW.minusSeconds(1)
                )
        );
    }

    @Test
    void shouldRejectLeaseExpiryAtClaim() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        1, 1, VALID_HASH,
                        NOW, NOW
                )
        );
    }

    @Test
    void shouldRejectLeaseCollapsedByNormalization() {

        assertThrows(
                IllegalArgumentException.class,
                () -> create(
                        1, 1, VALID_HASH,
                        NOW, NOW.plusNanos(999)
                )
        );
    }

    @Test
    void shouldNormalizeLeaseTimestamps() {

        Instant preciseTime = NOW.plusNanos(999);

        CommandAttempt attempt = create(
                1, 1, VALID_HASH,
                preciseTime,
                preciseTime.plusSeconds(30)
        );

        assertEquals(NOW, attempt.getClaimedAt());

        assertEquals(NOW, attempt.getUpdatedAt());

        assertEquals(
                NOW.plusSeconds(30),
                attempt.getLeaseExpiresAt()
        );
    }

    // F. Lease validity boundaries

    @Test
    void shouldRejectLeaseBeforeClaimTime() {

        assertFalse(
                validAttempt().hasValidLeaseAt(
                        NOW.minusNanos(1000)
                )
        );
    }

    @Test
    void shouldAcceptLeaseAtExactClaimTime() {

        assertTrue(
                validAttempt().hasValidLeaseAt(NOW)
        );
    }

    @Test
    void shouldAcceptLeaseOneMicrosecondBeforeExpiry() {

        CommandAttempt attempt = validAttempt();

        Instant beforeExpiry =
                NOW.plusSeconds(30).minusNanos(1000);

        assertTrue(
                attempt.hasValidLeaseAt(beforeExpiry)
        );

        assertFalse(
                attempt.isLeaseExpiredAt(beforeExpiry)
        );
    }

    @Test
    void shouldRejectLeaseAtExactExpiry() {

        CommandAttempt attempt = validAttempt();

        Instant expiry = NOW.plusSeconds(30);

        assertFalse(attempt.hasValidLeaseAt(expiry));

        assertTrue(attempt.isLeaseExpiredAt(expiry));
    }

    @Test
    void shouldRejectLeaseAfterExpiry() {

        CommandAttempt attempt = validAttempt();

        Instant afterExpiry = NOW.plusSeconds(31);

        assertFalse(attempt.hasValidLeaseAt(afterExpiry));

        assertTrue(attempt.isLeaseExpiredAt(afterExpiry));
    }
}