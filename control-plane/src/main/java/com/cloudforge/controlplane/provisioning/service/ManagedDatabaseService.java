package com.cloudforge.controlplane.provisioning.service;

import com.cloudforge.controlplane.config.ProvisioningProperties;
import com.cloudforge.controlplane.deployment.entity.Project;
import com.cloudforge.controlplane.deployment.exception.IdempotencyConflictException;
import com.cloudforge.controlplane.deployment.repository.ProjectRepository;
import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabasePageResponse;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseRequest;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseResponse;
import com.cloudforge.controlplane.provisioning.dto.ManagedDatabaseResult;
import com.cloudforge.controlplane.provisioning.dto.ProjectStorageResponse;
import com.cloudforge.controlplane.provisioning.entity.ManagedDatabase;
import com.cloudforge.controlplane.provisioning.exception.InvalidProvisioningRequestException;
import com.cloudforge.controlplane.provisioning.exception.ProvisioningException;
import com.cloudforge.controlplane.provisioning.repository.ManagedDatabaseRepository;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Accepts and reads requests for managed databases.
 *
 * Nothing here connects to the managed server. An accepted
 * request is an intent that a worker fulfils later.
 */
@Service
public class ManagedDatabaseService {

    public static final int MAX_PAGE_SIZE = 100;

    private final ProvisioningProperties properties;

    private final ProjectRepository projects;

    private final ManagedDatabaseRepository databases;

    private final StorageAccounting storage;

    private final Clock clock;

    public ManagedDatabaseService(
            ProvisioningProperties properties,
            ProjectRepository projects,
            ManagedDatabaseRepository databases,
            StorageAccounting storage,
            Clock clock
    ) {
        this.properties = properties;
        this.projects = projects;
        this.databases = databases;
        this.storage = storage;
        this.clock = clock;
    }

    /**
     * Stores the request, or returns the database that was
     * already stored for the same idempotency key.
     *
     * The project row orders the requests of a project, so its
     * limit, names and keys are checked without a race. The
     * capacity is reserved in the same transaction, so a request
     * that the storage pool cannot hold leaves nothing behind.
     *
     * @throws IdempotencyConflictException if the key belongs to a
     *                                      different request
     * @throws ProvisioningException if the project may not have
     *                               this database
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManagedDatabaseResult request(
            ManagedDatabaseRequest request
    ) {
        if (!properties.enabled()) {
            throw rejected(
                    ProvisioningException.Reason.PROVISIONING_DISABLED
            );
        }

        Project project = projects
                .findByNameForNoKeyUpdate(request.projectName())
                .orElseThrow(ManagedDatabaseService::unknownProject);

        Optional<ManagedDatabase> existing =
                databases.findByProject_IdAndIdempotencyKey(
                        project.getId(),
                        request.idempotencyKey()
                );

        if (existing.isPresent()) {

            if (!existing.get().getRequestFingerprint()
                    .equals(request.fingerprint())) {
                throw new IdempotencyConflictException();
            }

            return new ManagedDatabaseResult(
                    ManagedDatabaseResponse.of(existing.get()),
                    false
            );
        }

        if (databases.existsByProject_IdAndNameAndStatusNot(
                project.getId(),
                request.name(),
                ManagedDatabaseStatus.DELETED
        )) {
            throw rejected(
                    ProvisioningException.Reason.DATABASE_NAME_IN_USE
            );
        }

        if (databases.countByProject_IdAndStatusNot(
                project.getId(),
                ManagedDatabaseStatus.DELETED
        ) >= properties.maxDatabasesPerProject()) {
            throw rejected(
                    ProvisioningException.Reason.DATABASE_LIMIT_REACHED
            );
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);

        ManagedDatabase database = databases.saveAndFlush(
                new ManagedDatabase(project, request, now)
        );
        storage.reserve(database, now);

        return new ManagedDatabaseResult(
                ManagedDatabaseResponse.of(database),
                true
        );
    }

    /**
     * Records a confirmed deletion as an intent; the worker removes
     * the objects later. Repeating it returns the database as it is.
     *
     * @param confirmName the name of the database, repeated by the
     *                    caller
     * @throws ProvisioningException if the name differs or the
     *         database is being provisioned
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ManagedDatabaseResult delete(
            String projectName,
            UUID databaseId,
            String confirmName
    ) {
        if (!properties.enabled()) {
            throw rejected(
                    ProvisioningException.Reason.PROVISIONING_DISABLED
            );
        }

        Project project = project(projectName);

        // Locked, so a worker cannot start an attempt meanwhile.
        ManagedDatabase database = databases
                .findByIdForUpdate(databaseId)
                .filter(found -> found.getProject().getId()
                        .equals(project.getId()))
                .orElseThrow(() -> rejected(
                        ProvisioningException.Reason.DATABASE_NOT_FOUND
                ));

        if (!database.getName().equals(confirmName)) {
            throw rejected(
                    ProvisioningException.Reason.CONFIRMATION_MISMATCH
            );
        }

        switch (database.getStatus()) {
            case DELETING, DELETED -> {
                return new ManagedDatabaseResult(
                        ManagedDatabaseResponse.of(database),
                        false
                );
            }
            case PROVISIONING -> throw rejected(
                    ProvisioningException.Reason.DATABASE_BUSY
            );
            default -> {
                // REQUESTED, READY and FAILED can be deleted.
            }
        }

        Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        database.requestDeletion(
                now.isBefore(database.getUpdatedAt())
                        ? database.getUpdatedAt()
                        : now
        );
        databases.flush();

        return new ManagedDatabaseResult(
                ManagedDatabaseResponse.of(database),
                true
        );
    }

    @Transactional(readOnly = true)
    public ManagedDatabaseResponse get(
            String projectName,
            UUID databaseId
    ) {
        return ManagedDatabaseResponse.of(
                find(project(projectName), databaseId)
        );
    }

    /**
     * Returns one page in the order of the requests. Deleted
     * databases remain listed as history.
     *
     * @param after last database of the previous page, or null
     */
    @Transactional(readOnly = true)
    public ManagedDatabasePageResponse list(
            String projectName,
            UUID after,
            int limit
    ) {
        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new InvalidProvisioningRequestException(
                    "limit must be from 1 to " + MAX_PAGE_SIZE
            );
        }

        Project project = project(projectName);

        // One more row shows whether another page follows.
        Limit rows = Limit.of(limit + 1);
        List<ManagedDatabase> found;

        if (after == null) {
            found = databases.findByProject_IdOrderByCreatedAtAscIdAsc(
                    project.getId(),
                    rows
            );
        } else {
            ManagedDatabase last = find(project, after);
            found = databases.findPageAfter(
                    project.getId(),
                    last.getCreatedAt(),
                    last.getId(),
                    rows
            );
        }

        List<ManagedDatabase> page = found.subList(
                0,
                Math.min(limit, found.size())
        );

        return new ManagedDatabasePageResponse(
                page.stream().map(ManagedDatabaseResponse::of).toList(),
                found.size() > limit ? page.getLast().getId() : null
        );
    }

    /** Storage of the databases of a project that is not released. */
    @Transactional(readOnly = true)
    public ProjectStorageResponse storage(String projectName) {
        return storage.project(project(projectName));
    }

    private Project project(String projectName) {
        return projects.findByName(projectName)
                .orElseThrow(ManagedDatabaseService::unknownProject);
    }

    private ManagedDatabase find(Project project, UUID databaseId) {
        return databases
                .findByIdAndProject_Id(databaseId, project.getId())
                .orElseThrow(() -> rejected(
                        ProvisioningException.Reason.DATABASE_NOT_FOUND
                ));
    }

    private static ProvisioningException unknownProject() {
        return rejected(
                ProvisioningException.Reason.PROJECT_NOT_FOUND
        );
    }

    private static ProvisioningException rejected(
            ProvisioningException.Reason reason
    ) {
        return new ProvisioningException(reason);
    }
}
