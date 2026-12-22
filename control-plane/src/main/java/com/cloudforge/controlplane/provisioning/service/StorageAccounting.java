package com.cloudforge.controlplane.provisioning.service;

import com.cloudforge.controlplane.config.StorageProperties;
import com.cloudforge.controlplane.deployment.entity.Project;
import com.cloudforge.controlplane.provisioning.domain.ManagedDatabaseStatus;
import com.cloudforge.controlplane.provisioning.domain.StorageAllocationStatus;
import com.cloudforge.controlplane.provisioning.dto.ProjectStorageResponse;
import com.cloudforge.controlplane.provisioning.dto.StoragePoolResponse;
import com.cloudforge.controlplane.provisioning.entity.ManagedDatabase;
import com.cloudforge.controlplane.provisioning.exception.ProvisioningException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Capacity that managed databases reserve in the storage pool of
 * the managed instance.
 *
 * The reserved capacity of the pool is never stored as a number:
 * it is the sum of the allocations that are not released, counted
 * while the pool row is locked. A reservation therefore cannot
 * exceed the capacity, and a release that is repeated cannot give
 * capacity back twice. The measured size is only reported.
 */
@Service
public class StorageAccounting {

    public static final String POOL = "managed-postgres";

    public static final String BACKEND = "MANAGED_POSTGRES";

    private final JdbcTemplate jdbc;

    private final StorageProperties properties;

    public StorageAccounting(
            JdbcTemplate jdbc,
            StorageProperties properties
    ) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    /**
     * Reserves the requested capacity of a database that was just
     * stored, in the same transaction.
     *
     * Creates the pool or records its configured capacity, and
     * holds its row until the transaction ends, so reservations of
     * all projects are counted one after another.
     *
     * @throws ProvisioningException with STORAGE_CAPACITY_EXHAUSTED
     *         if the pool cannot hold the capacity
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void reserve(ManagedDatabase database, Instant now) {

        OffsetDateTime time = time(now);

        UUID pool = jdbc.queryForObject("""
                INSERT INTO storage_pools (
                    id, name, backend, capacity_bytes,
                    created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT (name) DO UPDATE
                SET capacity_bytes = EXCLUDED.capacity_bytes,
                    updated_at = CASE
                        WHEN storage_pools.capacity_bytes
                                = EXCLUDED.capacity_bytes
                        THEN storage_pools.updated_at
                        ELSE GREATEST(
                            storage_pools.updated_at,
                            EXCLUDED.updated_at
                        )
                    END
                RETURNING id
                """,
                UUID.class,
                UUID.randomUUID(),
                POOL,
                BACKEND,
                properties.capacityBytes(),
                time,
                time
        );

        long reserved = reserved(pool);
        long requested = database.getStorageBytes();

        // Compared without an addition, so nothing can overflow.
        if (requested <= 0
                || reserved > properties.capacityBytes() - requested) {
            throw new ProvisioningException(
                    ProvisioningException.Reason
                            .STORAGE_CAPACITY_EXHAUSTED
            );
        }

        jdbc.update("""
                INSERT INTO storage_allocations (
                    id, pool_id, project_id, managed_database_id,
                    backend_reference, requested_bytes, status,
                    created_at, updated_at
                )
                VALUES (?, ?, ?, ?, ?, ?, 'RESERVED', ?, ?)
                """,
                UUID.randomUUID(),
                pool,
                database.getProject().getId(),
                database.getId(),
                database.getDatabaseName(),
                requested,
                time,
                time
        );
    }

    /** Marks the storage of a database that became ready as used. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void attach(ManagedDatabase database, Instant now) {

        if (database.getStatus() != ManagedDatabaseStatus.READY) {
            throw new IllegalStateException(
                    "Only a ready database uses its storage"
            );
        }

        jdbc.update("""
                UPDATE storage_allocations
                SET status = 'ATTACHED',
                    updated_at = GREATEST(updated_at, ?)
                WHERE managed_database_id = ?
                  AND status = 'RESERVED'
                """,
                time(now),
                database.getId()
        );
    }

    /**
     * Gives the capacity of a deleted database back. Repeating it
     * changes nothing.
     *
     * @return whether this call released it
     * @throws IllegalStateException if the database is not deleted:
     *         its storage may still be in use
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean release(ManagedDatabase database, Instant now) {

        if (database.getStatus() != ManagedDatabaseStatus.DELETED) {
            throw new IllegalStateException(
                    "Storage of a database that is not deleted"
                            + " may still be in use"
            );
        }

        return jdbc.update("""
                UPDATE storage_allocations
                SET status = 'RELEASED',
                    released_at = GREATEST(created_at, ?),
                    updated_at = GREATEST(updated_at, ?)
                WHERE managed_database_id = ?
                  AND status <> 'RELEASED'
                """,
                time(now),
                time(now),
                database.getId()
        ) == 1;
    }

    /**
     * Records measured sizes, by generated database name. Sizes of
     * names without an allocation that is not released are ignored.
     *
     * @return allocations whose size was recorded
     */
    @Transactional
    public int record(Map<String, Long> sizes, Instant now) {

        OffsetDateTime time = time(now);
        int recorded = 0;

        for (Map.Entry<String, Long> size : sizes.entrySet()) {
            if (size.getValue() == null || size.getValue() < 0) {
                continue;
            }
            recorded += jdbc.update("""
                    UPDATE storage_allocations
                    SET used_bytes = ?,
                        measured_at = ?,
                        updated_at = GREATEST(updated_at, ?)
                    WHERE backend_reference = ?
                      AND status <> 'RELEASED'
                    """,
                    size.getValue(),
                    time,
                    time,
                    size.getKey()
            );
        }

        return recorded;
    }

    @Transactional(readOnly = true)
    public StoragePoolResponse pool() {

        long capacity = properties.capacityBytes();

        Map<String, Object> totals = jdbc.queryForMap("""
                SELECT COALESCE(SUM(a.requested_bytes), 0) AS reserved,
                       COALESCE(SUM(a.used_bytes), 0) AS used,
                       COUNT(a.id) AS allocations,
                       COUNT(a.id) FILTER (
                           WHERE a.used_bytes IS NULL
                       ) AS unmeasured
                FROM storage_allocations a
                JOIN storage_pools p ON p.id = a.pool_id
                WHERE p.name = ?
                  AND a.status <> 'RELEASED'
                """, POOL);

        long reserved = number(totals.get("reserved"));

        List<StoragePoolResponse.Over> over = jdbc.query("""
                SELECT a.managed_database_id, pr.name AS project,
                       d.name, a.requested_bytes, a.used_bytes,
                       a.measured_at
                FROM storage_allocations a
                JOIN storage_pools p ON p.id = a.pool_id
                JOIN projects pr ON pr.id = a.project_id
                JOIN managed_databases d
                    ON d.id = a.managed_database_id
                WHERE p.name = ?
                  AND a.status <> 'RELEASED'
                  AND a.used_bytes > a.requested_bytes
                ORDER BY a.created_at, a.id
                """,
                (row, index) -> new StoragePoolResponse.Over(
                        row.getObject(1, UUID.class),
                        row.getString(2),
                        row.getString(3),
                        row.getLong(4),
                        row.getLong(5),
                        instant(row, 6)
                ),
                POOL
        );

        return new StoragePoolResponse(
                POOL,
                BACKEND,
                capacity,
                reserved,
                Math.max(0, capacity - reserved),
                number(totals.get("used")),
                number(totals.get("allocations")),
                number(totals.get("unmeasured")),
                over
        );
    }

    @Transactional(readOnly = true)
    public ProjectStorageResponse project(Project project) {

        List<ProjectStorageResponse.Allocation> allocations =
                jdbc.query("""
                        SELECT a.managed_database_id, d.name, a.status,
                               a.requested_bytes, a.used_bytes,
                               a.measured_at
                        FROM storage_allocations a
                        JOIN managed_databases d
                            ON d.id = a.managed_database_id
                        WHERE a.project_id = ?
                          AND a.status <> 'RELEASED'
                        ORDER BY a.created_at, a.id
                        """,
                        (row, index) ->
                                new ProjectStorageResponse.Allocation(
                                        row.getObject(1, UUID.class),
                                        row.getString(2),
                                        StorageAllocationStatus.valueOf(
                                                row.getString(3)
                                        ),
                                        row.getLong(4),
                                        row.getObject(5, Long.class),
                                        instant(row, 6)
                                ),
                        project.getId()
                );

        long reserved = 0;
        long used = 0;
        for (ProjectStorageResponse.Allocation allocation : allocations) {
            reserved += allocation.requestedBytes();
            if (allocation.usedBytes() != null) {
                used += allocation.usedBytes();
            }
        }

        return new ProjectStorageResponse(
                project.getName(),
                reserved,
                used,
                List.copyOf(allocations)
        );
    }

    private long reserved(UUID pool) {
        return number(jdbc.queryForObject("""
                SELECT COALESCE(SUM(requested_bytes), 0)
                FROM storage_allocations
                WHERE pool_id = ?
                  AND status <> 'RELEASED'
                """, Object.class, pool));
    }

    /** SUM of BIGINT is NUMERIC; the capacity keeps it in range. */
    private static long number(Object value) {
        return ((Number) value).longValue();
    }

    private static Instant instant(ResultSet row, int column)
            throws SQLException {
        OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }

    private static OffsetDateTime time(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
