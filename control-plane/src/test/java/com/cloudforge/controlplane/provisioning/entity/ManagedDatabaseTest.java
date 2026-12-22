package com.cloudforge.controlplane.provisioning.entity;

import com.cloudforge.controlplane.deployment.entity.Project;
import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseRequest;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManagedDatabaseTest {

    private static final Instant NOW =
            Instant.parse("2026-12-22T10:00:00Z");

    private static final Duration TIMEOUT = Duration.ofMinutes(2);

    @Test
    void shouldOwnAnAttemptUntilItEnds() {

        ManagedDatabase database = requested();
        UUID operation = UUID.randomUUID();

        database.beginAttempt(operation, NOW.plusSeconds(1), TIMEOUT);

        assertThat(database.getStatus())
                .isEqualTo(ManagedDatabaseStatus.PROVISIONING);
        assertThat(database.getAttemptCount()).isEqualTo(1);
        assertThat(database.getOperationId()).isEqualTo(operation);
        assertThat(database.getOperationExpiresAt())
                .isEqualTo(NOW.plusSeconds(1).plus(TIMEOUT));
        assertThat(database.getNextAttemptAt())
                .isEqualTo(database.getOperationExpiresAt());

        database.completeProvisioning(NOW.plusSeconds(2));

        assertThat(database.getStatus())
                .isEqualTo(ManagedDatabaseStatus.READY);
        assertThat(database.getReadyAt()).isEqualTo(NOW.plusSeconds(2));
        assertThat(database.getUpdatedAt()).isEqualTo(NOW.plusSeconds(2));
        assertThat(database.getOperationId()).isNull();
        assertThat(database.getOperationExpiresAt()).isNull();
        assertThat(database.getNextAttemptAt()).isNull();
        assertThat(database.getErrorCode()).isNull();
    }

    @Test
    void shouldKeepTheReasonOfAFailureUntilTheNextSuccess() {

        ManagedDatabase database = requested();

        database.beginAttempt(UUID.randomUUID(), NOW, TIMEOUT);
        database.failAttempt(
                "SERVER_UNAVAILABLE",
                NOW.plusSeconds(1),
                NOW.plusSeconds(3)
        );

        assertThat(database.getStatus())
                .isEqualTo(ManagedDatabaseStatus.PROVISIONING);
        assertThat(database.getErrorCode()).isEqualTo("SERVER_UNAVAILABLE");
        assertThat(database.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(3));
        assertThat(database.getOperationId()).isNull();

        database.beginAttempt(UUID.randomUUID(), NOW.plusSeconds(3), TIMEOUT);

        assertThat(database.getAttemptCount()).isEqualTo(2);
        assertThat(database.getErrorCode()).isEqualTo("SERVER_UNAVAILABLE");

        database.completeProvisioning(NOW.plusSeconds(4));

        assertThat(database.getErrorCode()).isNull();
    }

    @Test
    void shouldFailWithoutAnotherAttempt() {

        ManagedDatabase database = requested();

        database.beginAttempt(UUID.randomUUID(), NOW, TIMEOUT);
        database.failAttempt("UNEXPECTED_OBJECT", NOW.plusSeconds(1), null);

        assertThat(database.getStatus())
                .isEqualTo(ManagedDatabaseStatus.FAILED);
        assertThat(database.getErrorCode()).isEqualTo("UNEXPECTED_OBJECT");
        assertThat(database.getNextAttemptAt()).isNull();
        assertThat(database.getOperationId()).isNull();
        assertThat(database.getReadyAt()).isNull();
    }

    @Test
    void shouldGiveUpWithTheLastKnownReason() {

        ManagedDatabase interrupted = requested();
        interrupted.beginAttempt(UUID.randomUUID(), NOW, TIMEOUT);
        interrupted.giveUp(NOW.plus(TIMEOUT));

        assertThat(interrupted.getStatus())
                .isEqualTo(ManagedDatabaseStatus.FAILED);
        assertThat(interrupted.getErrorCode())
                .isEqualTo("OPERATION_INTERRUPTED");
        assertThat(interrupted.getOperationId()).isNull();
        assertThat(interrupted.getOperationExpiresAt()).isNull();
        assertThat(interrupted.getNextAttemptAt()).isNull();

        ManagedDatabase retried = requested();
        retried.beginAttempt(UUID.randomUUID(), NOW, TIMEOUT);
        retried.failAttempt("SERVER_ERROR", NOW, NOW.plusSeconds(2));
        retried.giveUp(NOW.plusSeconds(2));

        assertThat(retried.getErrorCode()).isEqualTo("SERVER_ERROR");
    }

    @Test
    void shouldRefuseTransitionsOutsideTheLifecycle() {

        ManagedDatabase requested = requested();

        assertThatThrownBy(() -> requested.completeProvisioning(NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> requested.failAttempt("SERVER_ERROR",
                NOW, null))
                .isInstanceOf(IllegalStateException.class);

        ManagedDatabase ready = requested();
        ready.beginAttempt(UUID.randomUUID(), NOW, TIMEOUT);
        ready.completeProvisioning(NOW);

        assertThatThrownBy(() -> ready.beginAttempt(UUID.randomUUID(),
                NOW, TIMEOUT))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ready.giveUp(NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ready.completeProvisioning(NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThat(ready.getStatus()).isEqualTo(ManagedDatabaseStatus.READY);
    }

    @Test
    void shouldRefuseAChangeBeforeThePreviousOne() {

        ManagedDatabase database = requested();

        assertThatThrownBy(() -> database.beginAttempt(
                UUID.randomUUID(),
                NOW.minusMillis(1),
                TIMEOUT
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void shouldRecordCredentialsOfAReadyDatabaseOnly() {

        ManagedDatabase requested = requested();

        assertThatThrownBy(() -> requested.recordCredentials(NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThat(requested.getCredentialsIssuedAt()).isNull();

        ManagedDatabase ready = requested();
        ready.beginAttempt(UUID.randomUUID(), NOW, TIMEOUT);
        ready.completeProvisioning(NOW.plusSeconds(1));

        assertThat(ready.getCredentialsIssuedAt()).isNull();

        ready.recordCredentials(NOW.plusSeconds(2));
        ready.recordCredentials(NOW.plusSeconds(3));

        assertThat(ready.getCredentialsIssuedAt())
                .isEqualTo(NOW.plusSeconds(3));
        assertThat(ready.getUpdatedAt()).isEqualTo(NOW.plusSeconds(3));

        assertThatThrownBy(() -> ready.recordCredentials(
                NOW.plusSeconds(2)
        )).isInstanceOf(IllegalArgumentException.class);
        assertThat(ready.getCredentialsIssuedAt())
                .isEqualTo(NOW.plusSeconds(3));
    }

    @Test
    void shouldDeleteThroughItsOwnAttempts() {

        ManagedDatabase database = requested();
        database.beginAttempt(UUID.randomUUID(), NOW, TIMEOUT);
        database.failAttempt("SERVER_ERROR", NOW.plusSeconds(1), NOW.plusSeconds(3));
        database.beginAttempt(UUID.randomUUID(), NOW.plusSeconds(3), TIMEOUT);
        database.completeProvisioning(NOW.plusSeconds(4));

        // A ready database is not worked on until it is deleted.
        assertThatThrownBy(() -> database.beginAttempt(
                UUID.randomUUID(),
                NOW.plusSeconds(5),
                TIMEOUT
        )).isInstanceOf(IllegalStateException.class);

        database.requestDeletion(NOW.plusSeconds(5));

        assertThat(database.getStatus())
                .isEqualTo(ManagedDatabaseStatus.DELETING);
        assertThat(database.getAttemptCount()).isZero();
        assertThat(database.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(5));
        assertThat(database.getReadyAt()).isEqualTo(NOW.plusSeconds(4));

        database.beginAttempt(UUID.randomUUID(), NOW.plusSeconds(6), TIMEOUT);
        assertThat(database.getStatus())
                .isEqualTo(ManagedDatabaseStatus.DELETING);
        database.failAttempt(
                "SERVER_UNAVAILABLE",
                NOW.plusSeconds(7),
                NOW.plusSeconds(9)
        );
        assertThat(database.getStatus())
                .isEqualTo(ManagedDatabaseStatus.DELETING);
        assertThat(database.getErrorCode()).isEqualTo("SERVER_UNAVAILABLE");

        database.beginAttempt(UUID.randomUUID(), NOW.plusSeconds(9), TIMEOUT);
        database.completeDeletion(NOW.plusSeconds(10));

        assertThat(database.getStatus())
                .isEqualTo(ManagedDatabaseStatus.DELETED);
        assertThat(database.getDeletedAt()).isEqualTo(NOW.plusSeconds(10));
        assertThat(database.getErrorCode()).isNull();
        assertThat(database.getOperationId()).isNull();
        assertThat(database.getNextAttemptAt()).isNull();
        assertThatThrownBy(() -> database.requestDeletion(NOW.plusSeconds(11)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldGiveUpADeletionAndAllowItAgain() {

        ManagedDatabase database = requested();
        database.requestDeletion(NOW.plusSeconds(1));
        database.beginAttempt(UUID.randomUUID(), NOW.plusSeconds(1), TIMEOUT);
        database.failAttempt("UNEXPECTED_OBJECT", NOW.plusSeconds(2), null);

        assertThat(database.getStatus())
                .isEqualTo(ManagedDatabaseStatus.FAILED);
        assertThat(database.getErrorCode()).isEqualTo("UNEXPECTED_OBJECT");
        assertThat(database.getDeletedAt()).isNull();

        database.requestDeletion(NOW.plusSeconds(3));

        assertThat(database.getStatus())
                .isEqualTo(ManagedDatabaseStatus.DELETING);
        assertThat(database.getErrorCode()).isNull();
        assertThat(database.getAttemptCount()).isZero();

        ManagedDatabase provisioning = requested();
        provisioning.beginAttempt(UUID.randomUUID(), NOW, TIMEOUT);
        assertThatThrownBy(() -> provisioning.requestDeletion(NOW))
                .isInstanceOf(IllegalStateException.class);
    }

    private static ManagedDatabase requested() {
        return new ManagedDatabase(
                new Project("shop", NOW),
                new ManagedDatabaseRequest(
                        UUID.randomUUID(),
                        "shop",
                        "orders",
                        ManagedDatabaseRequest.MIN_STORAGE_BYTES
                ),
                NOW
        );
    }
}
