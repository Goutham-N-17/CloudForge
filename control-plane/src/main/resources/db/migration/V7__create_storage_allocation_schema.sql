-- ============================================================
-- CLOUDFORGE DATABASE SCHEMA V7
-- Storage Allocations of Managed Databases
--
-- Every managed database reserves its requested capacity in the
-- pool of the managed instance when it is requested, and gives it
-- back only when it is deleted. The reserved capacity of a pool is
-- the sum of its allocations that are not released, so it cannot
-- be counted twice. The measured size is reported next to it; no
-- disk quota is enforced.
-- ============================================================

-- ============================================================
-- STORAGE POOLS
-- One pool per storage backend. The capacity is configuration of
-- the Control Plane and is recorded with every reservation.
-- ============================================================

CREATE TABLE storage_pools (

    id UUID NOT NULL,
    name VARCHAR(63) NOT NULL,
    backend VARCHAR(32) NOT NULL,
    capacity_bytes BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT pk_storage_pools
        PRIMARY KEY (id),

    CONSTRAINT uq_storage_pools_name
        UNIQUE (name),

    CONSTRAINT ck_storage_pools_name
        CHECK (name ~ '^[a-z][a-z0-9-]{0,62}$'),

    CONSTRAINT ck_storage_pools_backend
        CHECK (backend IN ('MANAGED_POSTGRES')),

    CONSTRAINT ck_storage_pools_capacity
        CHECK (capacity_bytes > 0),

    CONSTRAINT ck_storage_pools_times
        CHECK (updated_at >= created_at)
);

-- ============================================================
-- STORAGE ALLOCATIONS
-- The capacity that one managed database reserved. The backend
-- reference is the generated name of the database on the managed
-- instance: never a path, a device or a name chosen by a caller.
-- ============================================================

CREATE TABLE storage_allocations (

    id UUID NOT NULL,
    pool_id UUID NOT NULL,
    project_id UUID NOT NULL,
    managed_database_id UUID NOT NULL,
    backend_reference VARCHAR(63) NOT NULL,
    requested_bytes BIGINT NOT NULL,

    -- Last measured size; reported, not enforced.
    used_bytes BIGINT,
    measured_at TIMESTAMPTZ,

    status VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    released_at TIMESTAMPTZ,

    CONSTRAINT pk_storage_allocations
        PRIMARY KEY (id),

    CONSTRAINT fk_storage_allocations_pool
        FOREIGN KEY (pool_id)
        REFERENCES storage_pools (id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_storage_allocations_project
        FOREIGN KEY (project_id)
        REFERENCES projects (id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_storage_allocations_database
        FOREIGN KEY (managed_database_id)
        REFERENCES managed_databases (id)
        ON DELETE RESTRICT,

    -- One allocation per database, and per object on the backend.
    CONSTRAINT uq_storage_allocations_database
        UNIQUE (managed_database_id),

    CONSTRAINT uq_storage_allocations_backend_reference
        UNIQUE (backend_reference),

    CONSTRAINT ck_storage_allocations_backend_reference
        CHECK (backend_reference ~ '^cfdb_[0-9a-f]{32}$'),

    CONSTRAINT ck_storage_allocations_requested
        CHECK (requested_bytes > 0),

    CONSTRAINT ck_storage_allocations_used
        CHECK (used_bytes >= 0),

    CONSTRAINT ck_storage_allocations_measurement
        CHECK ((used_bytes IS NULL) = (measured_at IS NULL)),

    CONSTRAINT ck_storage_allocations_status
        CHECK (status IN ('RESERVED', 'ATTACHED', 'RELEASED')),

    CONSTRAINT ck_storage_allocations_released
        CHECK ((status = 'RELEASED') = (released_at IS NOT NULL)),

    CONSTRAINT ck_storage_allocations_times
        CHECK (
            updated_at >= created_at
            AND (released_at IS NULL OR released_at >= created_at)
        )
);

-- Sums the capacity that a pool has reserved.
CREATE INDEX ix_storage_allocations_active
    ON storage_allocations (pool_id)
    WHERE status <> 'RELEASED';

CREATE INDEX ix_storage_allocations_project
    ON storage_allocations (project_id);

-- ============================================================
-- EXISTING DATABASES
-- Databases requested before this version keep their capacity:
-- every one that is not deleted receives its allocation. The
-- capacity of the pool is replaced by the configured one with the
-- next reservation.
-- ============================================================

INSERT INTO storage_pools (
    id, name, backend, capacity_bytes, created_at, updated_at
)
SELECT gen_random_uuid(), 'managed-postgres', 'MANAGED_POSTGRES',
       SUM(storage_bytes), now(), now()
FROM managed_databases
WHERE status <> 'DELETED'
HAVING COUNT(*) > 0;

INSERT INTO storage_allocations (
    id, pool_id, project_id, managed_database_id, backend_reference,
    requested_bytes, status, created_at, updated_at
)
SELECT gen_random_uuid(), p.id, d.project_id, d.id, d.database_name,
       d.storage_bytes,
       CASE WHEN d.ready_at IS NULL THEN 'RESERVED' ELSE 'ATTACHED' END,
       d.created_at, d.updated_at
FROM managed_databases d
JOIN storage_pools p ON p.name = 'managed-postgres'
WHERE d.status <> 'DELETED';
