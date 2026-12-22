-- ============================================================
-- CLOUDFORGE DATABASE SCHEMA V5
-- Project Access Tokens and Managed Databases
-- ============================================================


-- ============================================================
-- SECTION 1: PROJECT ACCESS TOKENS
--
-- A token acts for one project. Only its hash is stored.
-- ============================================================

CREATE TABLE project_access_tokens (

    id UUID NOT NULL,
    project_id UUID NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,

    CONSTRAINT pk_project_access_tokens
        PRIMARY KEY (id),

    CONSTRAINT fk_project_access_tokens_project
        FOREIGN KEY (project_id)
        REFERENCES projects (id)
        ON DELETE RESTRICT,

    CONSTRAINT uq_project_access_tokens_hash
        UNIQUE (token_hash),

    CONSTRAINT ck_project_access_tokens_hash
        CHECK (
            token_hash ~ '^[0-9a-f]{64}$'
        ),

    CONSTRAINT ck_project_access_tokens_time
        CHECK (
            expires_at > created_at
            AND (
                revoked_at IS NULL
                OR revoked_at >= created_at
            )
        )
);

CREATE INDEX idx_project_access_tokens_project
    ON project_access_tokens (project_id, created_at, id);


-- ============================================================
-- SECTION 2: MANAGED DATABASES
--
-- One accepted request for a database on the managed server.
-- The row is committed before anything is created there, and
-- it is kept after the database was deleted.
-- ============================================================

CREATE TABLE managed_databases (

    -- --------------------------------------------------------
    -- A. Identity and ownership
    -- --------------------------------------------------------

    id UUID NOT NULL,
    project_id UUID NOT NULL,
    name VARCHAR(63) NOT NULL,

    -- --------------------------------------------------------
    -- B. Accepted request
    -- --------------------------------------------------------

    storage_bytes BIGINT NOT NULL,
    idempotency_key UUID NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,

    -- --------------------------------------------------------
    -- C. Generated names on the managed server
    -- --------------------------------------------------------

    database_name VARCHAR(63) NOT NULL,
    role_name VARCHAR(63) NOT NULL,

    -- --------------------------------------------------------
    -- D. Lifecycle
    -- --------------------------------------------------------

    status VARCHAR(20) NOT NULL,
    error_code VARCHAR(50),

    -- --------------------------------------------------------
    -- E. Exclusive ownership of the current operation
    -- --------------------------------------------------------

    attempt_count INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ,
    operation_id UUID,
    operation_expires_at TIMESTAMPTZ,

    -- --------------------------------------------------------
    -- F. Auditing and concurrency
    -- --------------------------------------------------------

    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    ready_at TIMESTAMPTZ,
    deleted_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT pk_managed_databases
        PRIMARY KEY (id),

    CONSTRAINT fk_managed_databases_project
        FOREIGN KEY (project_id)
        REFERENCES projects (id)
        ON DELETE RESTRICT,

    -- A key belongs to its project, so projects cannot collide
    -- with or learn about each other's keys.
    CONSTRAINT uq_managed_databases_idempotency_key
        UNIQUE (project_id, idempotency_key),

    CONSTRAINT uq_managed_databases_database_name
        UNIQUE (database_name),

    CONSTRAINT uq_managed_databases_role_name
        UNIQUE (role_name),

    CONSTRAINT ck_managed_databases_name
        CHECK (
            name ~ '^[a-z0-9]([a-z0-9-]*[a-z0-9])?$'
        ),

    CONSTRAINT ck_managed_databases_storage
        CHECK (storage_bytes > 0),

    CONSTRAINT ck_managed_databases_fingerprint
        CHECK (
            request_fingerprint ~ '^[0-9a-f]{64}$'
        ),

    -- The names contain the identity of the row and nothing
    -- that a caller can choose.
    CONSTRAINT ck_managed_databases_generated_names
        CHECK (
            database_name = 'cfdb_' || replace(id::text, '-', '')
            AND role_name = 'cfrole_' || replace(id::text, '-', '')
        ),

    CONSTRAINT ck_managed_databases_status
        CHECK (
            status IN (
                'REQUESTED',
                'PROVISIONING',
                'READY',
                'FAILED',
                'DELETING',
                'DELETED'
            )
        ),

    -- A failure always has a reason. A repeated operation keeps
    -- the reason of its last attempt.
    CONSTRAINT ck_managed_databases_error
        CHECK (
            (
                error_code IS NULL
                AND status <> 'FAILED'
            )
            OR (
                error_code ~ '^[A-Z][A-Z0-9_]*$'
                AND error_code IS NOT NULL
                AND status IN (
                    'PROVISIONING',
                    'FAILED',
                    'DELETING'
                )
            )
        ),

    CONSTRAINT ck_managed_databases_operation
        CHECK (
            attempt_count >= 0
            AND (operation_id IS NULL)
                = (operation_expires_at IS NULL)
            AND (
                operation_id IS NULL
                OR status IN ('PROVISIONING', 'DELETING')
            )
            AND (next_attempt_at IS NOT NULL)
                = (
                    status IN (
                        'REQUESTED',
                        'PROVISIONING',
                        'DELETING'
                    )
                )
        ),

    CONSTRAINT ck_managed_databases_lifecycle_time
        CHECK (
            updated_at >= created_at
            AND (ready_at IS NULL OR ready_at >= created_at)
            AND (status <> 'READY' OR ready_at IS NOT NULL)
            AND (status = 'DELETED') = (deleted_at IS NOT NULL)
            AND (deleted_at IS NULL OR deleted_at >= created_at)
        ),

    CONSTRAINT ck_managed_databases_version
        CHECK (version >= 0)
);

-- A. A name can be used again after the deletion

CREATE UNIQUE INDEX uq_managed_databases_active_name
    ON managed_databases (project_id, name)
    WHERE status <> 'DELETED';

-- B. Deterministic pages of one project

CREATE INDEX idx_managed_databases_project_page
    ON managed_databases (project_id, created_at, id);

-- C. Work that is waiting for the provisioning worker

CREATE INDEX idx_managed_databases_pending
    ON managed_databases (next_attempt_at, id)
    WHERE status IN ('REQUESTED', 'PROVISIONING', 'DELETING');
