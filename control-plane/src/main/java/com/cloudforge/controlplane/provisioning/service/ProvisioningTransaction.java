package com.cloudforge.controlplane.provisioning.service;

import com.cloudforge.controlplane.config.ProvisioningProperties;
import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.provisioning.dto.ProvisioningOperation;
import com.cloudforge.controlplane.provisioning.entity.ManagedDatabase;
import com.cloudforge.controlplane.provisioning.repository.ManagedDatabaseRepository;
import com.cloudforge.controlplane.provisioning.server.ManagedObjects;
import com.cloudforge.controlplane.provisioning.server.ManagedServerException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * Short transactions around an attempt. None of them contains a
 * call to the managed server.
 */
@Service
public class ProvisioningTransaction {

    private static final Duration MAX_DELAY = Duration.ofMinutes(1);

    private final ManagedDatabaseRepository databases;

    private final StorageAccounting storage;

    private final ProvisioningProperties properties;

    private final Clock clock;

    public ProvisioningTransaction(
            ManagedDatabaseRepository databases,
            StorageAccounting storage,
            ProvisioningProperties properties,
            Clock clock
    ) {
        this.databases = databases;
        this.storage = storage;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public boolean hasWork() {
        return databases.existsWork(now());
    }

    /**
     * Takes the next due request for one attempt.
     *
     * A request whose last attempt never finished fails here if it
     * has no attempts left, and the next one is tried.
     */
    @Transactional(
            propagation = Propagation.REQUIRES_NEW,
            isolation = Isolation.READ_COMMITTED
    )
    public Optional<ProvisioningOperation> begin() {

        Instant now = now();

        for (;;) {

            Optional<ManagedDatabase> due = databases.findWork(now);

            if (due.isEmpty()) {
                return Optional.empty();
            }

            ManagedDatabase database = due.get();

            if (database.getAttemptCount()
                    >= properties.maxAttempts()) {
                database.giveUp(atLeast(database, now));
                databases.flush();
                continue;
            }

            UUID operationId = UUID.randomUUID();

            database.beginAttempt(
                    operationId,
                    atLeast(database, now),
                    Duration.ofSeconds(
                            properties.operationTimeoutSeconds()
                    )
            );
            databases.flush();

            return Optional.of(new ProvisioningOperation(
                    database.getId(),
                    operationId,
                    database.getAttemptCount(),
                    new ManagedObjects(
                            database.getId(),
                            database.getDatabaseName(),
                            database.getRoleName()
                    ),
                    database.getStatus() == ManagedDatabaseStatus.DELETING
            ));
        }
    }

    /**
     * Returns false if the attempt no longer owns the request. The
     * storage becomes used with the result, or is released with the
     * deletion, in the same transaction.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean succeed(ProvisioningOperation operation) {
        return finish(operation, (database, now) -> {
            if (operation.deletion()) {
                database.completeDeletion(now);
                storage.release(database, now);
            } else {
                database.completeProvisioning(now);
                storage.attach(database, now);
            }
        });
    }

    /** Returns false if the attempt no longer owns the request. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean fail(
            ProvisioningOperation operation,
            ManagedServerException.Reason reason
    ) {
        boolean retry = reason.isRetryable()
                && operation.attempt() < properties.maxAttempts();

        return finish(operation, (database, now) -> database.failAttempt(
                reason.name(),
                now,
                retry ? now.plus(delay(operation.attempt())) : null
        ));
    }

    /** 2, 4, 8 seconds and so on, at most one minute. */
    static Duration delay(int attempt) {
        return attempt > 5
                ? MAX_DELAY
                : Duration.ofSeconds(1L << attempt);
    }

    private boolean finish(
            ProvisioningOperation operation,
            BiConsumer<ManagedDatabase, Instant> change
    ) {
        ManagedDatabase database = databases
                .findByIdForUpdate(operation.databaseId())
                .orElseThrow();

        if (!operation.operationId()
                .equals(database.getOperationId())) {
            return false;
        }

        change.accept(database, atLeast(database, now()));
        databases.flush();

        return true;
    }

    /** Keeps the times of a row in order if the clock steps back. */
    private static Instant atLeast(
            ManagedDatabase database,
            Instant now
    ) {
        return now.isBefore(database.getUpdatedAt())
                ? database.getUpdatedAt()
                : now;
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
