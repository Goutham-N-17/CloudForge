-- ============================================================
-- CloudForge Core Database Schema
-- Migration: V1
-- Database: PostgreSQL
-- ============================================================

-- ============================================================
-- SECTION 1: NODE REGISTRY
-- ============================================================

CREATE TABLE nodes (

    -- --------------------------------------------------------
    -- A. Node identity
    -- --------------------------------------------------------

    id UUID NOT NULL,
    node_name VARCHAR(128) NOT NULL,
    hostname VARCHAR(255) NOT NULL,

    -- --------------------------------------------------------
    -- B. System information
    -- --------------------------------------------------------

    platform VARCHAR(50) NOT NULL,
    architecture VARCHAR(50) NOT NULL,
    os_version VARCHAR(128),
    agent_version VARCHAR(50) NOT NULL,

    -- --------------------------------------------------------
    -- C. Resource capacity
    -- --------------------------------------------------------

    cpu_capacity_millicores INTEGER NOT NULL,
    memory_capacity_mib BIGINT NOT NULL,
    disk_capacity_mib BIGINT,

    -- --------------------------------------------------------
    -- D. Latest resource utilization
    -- --------------------------------------------------------

    cpu_usage_percent DOUBLE PRECISION,
    memory_used_mib BIGINT,
    disk_free_mib BIGINT,
    running_workloads INTEGER,

    -- --------------------------------------------------------
    -- E. Lifecycle and heartbeat management
    -- --------------------------------------------------------

    status VARCHAR(20) NOT NULL DEFAULT 'REGISTERING',

    registration_epoch BIGINT NOT NULL DEFAULT 1,

    last_heartbeat_sequence BIGINT NOT NULL DEFAULT 0,

    last_heartbeat_at TIMESTAMPTZ,

    status_changed_at TIMESTAMPTZ NOT NULL,

    last_inventory_at TIMESTAMPTZ,

    reconciliation_required BOOLEAN NOT NULL DEFAULT TRUE,

    -- --------------------------------------------------------
    -- F. Audit and concurrency
    -- --------------------------------------------------------

    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    removed_at TIMESTAMPTZ,

    version BIGINT NOT NULL DEFAULT 0,

    -- --------------------------------------------------------
    -- G. Primary key and unique constraints
    -- --------------------------------------------------------

    CONSTRAINT pk_nodes
        PRIMARY KEY (id),

    CONSTRAINT uq_nodes_node_name
        UNIQUE (node_name),

    -- --------------------------------------------------------
    -- H. Identity validation
    -- --------------------------------------------------------

    CONSTRAINT ck_nodes_identity
        CHECK (
            BTRIM(node_name) <> ''
            AND BTRIM(hostname) <> ''
            AND BTRIM(platform) <> ''
            AND BTRIM(architecture) <> ''
            AND BTRIM(agent_version) <> ''
        ),

    -- --------------------------------------------------------
    -- I. Lifecycle status validation
    -- --------------------------------------------------------

    CONSTRAINT ck_nodes_status
        CHECK (
            status IN (
                'REGISTERING',
                'READY',
                'SUSPECT',
                'UNREACHABLE',
                'DRAINING',
                'DISABLED',
                'REMOVED'
            )
        ),

    -- --------------------------------------------------------
    -- J. Resource capacity validation
    -- --------------------------------------------------------

    CONSTRAINT ck_nodes_capacity
        CHECK (
            cpu_capacity_millicores > 0
            AND memory_capacity_mib > 0
            AND (
                disk_capacity_mib IS NULL
                OR disk_capacity_mib > 0
            )
        ),

    -- --------------------------------------------------------
    -- K. Resource utilization validation
    -- --------------------------------------------------------

    CONSTRAINT ck_nodes_utilization
        CHECK (
            (
                cpu_usage_percent IS NULL
                OR cpu_usage_percent BETWEEN 0 AND 100
            )
            AND (
                memory_used_mib IS NULL
                OR memory_used_mib
                    BETWEEN 0 AND memory_capacity_mib
            )
            AND (
                disk_free_mib IS NULL
                OR (
                    disk_free_mib >= 0
                    AND (
                        disk_capacity_mib IS NULL
                        OR disk_free_mib <= disk_capacity_mib
                    )
                )
            )
            AND (
                running_workloads IS NULL
                OR running_workloads >= 0
            )
        ),

    -- --------------------------------------------------------
    -- L. Heartbeat ordering validation
    -- --------------------------------------------------------

    CONSTRAINT ck_nodes_epoch
        CHECK (registration_epoch > 0),

    CONSTRAINT ck_nodes_sequence
        CHECK (last_heartbeat_sequence >= 0),

    -- --------------------------------------------------------
    -- M. Optimistic locking validation
    -- --------------------------------------------------------

    CONSTRAINT ck_nodes_version
        CHECK (version >= 0),

    -- --------------------------------------------------------
    -- N. Logical removal consistency
    -- --------------------------------------------------------

    CONSTRAINT ck_nodes_removal
        CHECK (
            (
                status = 'REMOVED'
                AND removed_at IS NOT NULL
            )
            OR (
                status <> 'REMOVED'
                AND removed_at IS NULL
            )
        )

);
-- ============================================================
-- SECTION 2: NODE METRICS
-- ============================================================

CREATE TABLE node_metrics (

    -- --------------------------------------------------------
    -- A. Identity and relationships
    -- --------------------------------------------------------

    id BIGINT GENERATED ALWAYS AS IDENTITY,

    node_id UUID NOT NULL,

    registration_epoch BIGINT NOT NULL,

    heartbeat_sequence BIGINT NOT NULL,

    -- --------------------------------------------------------
    -- B. Resource utilization and capacity
    -- --------------------------------------------------------

    cpu_usage_percent DOUBLE PRECISION NOT NULL,

    memory_used_mib BIGINT NOT NULL,

    memory_capacity_mib BIGINT NOT NULL,

    disk_free_mib BIGINT,

    disk_capacity_mib BIGINT,

    running_workloads INTEGER NOT NULL,

    cpu_capacity_millicores INTEGER NOT NULL,

    -- --------------------------------------------------------
    -- C. Timestamps
    -- --------------------------------------------------------

    sampled_at TIMESTAMPTZ NOT NULL,

    created_at TIMESTAMPTZ NOT NULL,

    -- --------------------------------------------------------
    -- D. Primary key
    -- --------------------------------------------------------

    CONSTRAINT pk_node_metrics
        PRIMARY KEY (id),

    -- --------------------------------------------------------
    -- E. Foreign key
    -- --------------------------------------------------------

    CONSTRAINT fk_node_metrics_node
        FOREIGN KEY (node_id)
        REFERENCES nodes (id)
        ON DELETE RESTRICT,

    -- --------------------------------------------------------
    -- F. Duplicate heartbeat protection
    -- --------------------------------------------------------

    CONSTRAINT uq_node_metrics_heartbeat
        UNIQUE (
            node_id,
            registration_epoch,
            heartbeat_sequence
        ),

    -- --------------------------------------------------------
    -- G. Heartbeat ordering validation
    -- --------------------------------------------------------

    CONSTRAINT ck_node_metrics_epoch
        CHECK (registration_epoch > 0),

    CONSTRAINT ck_node_metrics_sequence
        CHECK (heartbeat_sequence > 0),

    -- --------------------------------------------------------
    -- H. CPU utilization validation
    -- --------------------------------------------------------

    CONSTRAINT ck_node_metrics_cpu
        CHECK (
            cpu_usage_percent BETWEEN 0 AND 100
        ),

    -- --------------------------------------------------------
    -- I. Memory validation
    -- --------------------------------------------------------

    CONSTRAINT ck_node_metrics_memory
        CHECK (
            memory_capacity_mib > 0
            AND memory_used_mib
                BETWEEN 0 AND memory_capacity_mib
        ),

    -- --------------------------------------------------------
    -- J. Disk validation
    -- --------------------------------------------------------

    CONSTRAINT ck_node_metrics_disk
        CHECK (
            (
                disk_capacity_mib IS NULL
                OR disk_capacity_mib > 0
            )
            AND (
                disk_free_mib IS NULL
                OR (
                    disk_free_mib >= 0
                    AND (
                        disk_capacity_mib IS NULL
                        OR disk_free_mib <= disk_capacity_mib
                    )
                )
            )
        ),

    -- --------------------------------------------------------
    -- K. Workload count validation
    -- --------------------------------------------------------

    CONSTRAINT ck_node_metrics_workloads
        CHECK (running_workloads >= 0),

    -- --------------------------------------------------------
    -- L. CPU capacity validation
    -- --------------------------------------------------------

    CONSTRAINT ck_node_metrics_cpu_capacity
        CHECK (cpu_capacity_millicores > 0)

);
-- ============================================================
-- SECTION 3: ENROLLMENT TOKENS
-- ============================================================

CREATE TABLE enrollment_tokens (

    -- --------------------------------------------------------
    -- A. Identity and security
    -- --------------------------------------------------------

    id UUID NOT NULL,

    token_hash VARCHAR(64) NOT NULL,

    description VARCHAR(255),

    -- --------------------------------------------------------
    -- B. Token validity
    -- --------------------------------------------------------

    created_at TIMESTAMPTZ NOT NULL,

    expires_at TIMESTAMPTZ NOT NULL,

    consumed_at TIMESTAMPTZ,

    revoked_at TIMESTAMPTZ,

    -- --------------------------------------------------------
    -- C. Registration auditing
    -- --------------------------------------------------------

    consumed_by_node_id UUID,

    -- --------------------------------------------------------
    -- D. Primary key
    -- --------------------------------------------------------

    CONSTRAINT pk_enrollment_tokens
        PRIMARY KEY (id),

    -- --------------------------------------------------------
    -- E. Token uniqueness
    -- --------------------------------------------------------

    CONSTRAINT uq_enrollment_tokens_hash
        UNIQUE (token_hash),

    -- --------------------------------------------------------
    -- F. Node relationship
    -- --------------------------------------------------------

    CONSTRAINT fk_enrollment_tokens_node
        FOREIGN KEY (consumed_by_node_id)
        REFERENCES nodes (id)
        ON DELETE RESTRICT,

    CONSTRAINT uq_enrollment_tokens_consumed_node
        UNIQUE (consumed_by_node_id),

    -- --------------------------------------------------------
    -- G. Token hash validation
    -- --------------------------------------------------------

    CONSTRAINT ck_enrollment_tokens_hash
        CHECK (
            token_hash ~ '^[0-9a-f]{64}$'
        ),

    -- --------------------------------------------------------
    -- H. Expiration validation
    -- --------------------------------------------------------

    CONSTRAINT ck_enrollment_tokens_expiry
        CHECK (
            expires_at > created_at
        ),

    -- --------------------------------------------------------
    -- I. Consumption consistency
    -- --------------------------------------------------------

    CONSTRAINT ck_enrollment_tokens_consumption
        CHECK (
            (
                consumed_at IS NULL
                AND consumed_by_node_id IS NULL
            )
            OR (
                consumed_at IS NOT NULL
                AND consumed_by_node_id IS NOT NULL
            )
        ),

    -- --------------------------------------------------------
    -- J. Consumption timestamp validation
    -- --------------------------------------------------------

    CONSTRAINT ck_enrollment_tokens_consumed_time
        CHECK (
            consumed_at IS NULL
            OR (
                consumed_at >= created_at
                AND consumed_at < expires_at
            )
        ),

    -- --------------------------------------------------------
    -- K. Revocation timestamp validation
    -- --------------------------------------------------------

    CONSTRAINT ck_enrollment_tokens_revocation
        CHECK (
            revoked_at IS NULL
            OR revoked_at >= created_at
        ),

    -- --------------------------------------------------------
    -- L. Terminal state consistency
    -- --------------------------------------------------------

    CONSTRAINT ck_enrollment_tokens_terminal_state
        CHECK (
            consumed_at IS NULL
            OR revoked_at IS NULL
        )

);
-- ============================================================
-- SECTION 4: NODE CREDENTIALS
-- ============================================================

CREATE TABLE node_credentials (

    -- --------------------------------------------------------
    -- A. Identity and ownership
    -- --------------------------------------------------------

    id UUID NOT NULL,

    node_id UUID NOT NULL,

    credential_hash VARCHAR(64) NOT NULL,

    -- --------------------------------------------------------
    -- B. Credential lifecycle
    -- --------------------------------------------------------

    created_at TIMESTAMPTZ NOT NULL,

    revoked_at TIMESTAMPTZ,

    revocation_reason VARCHAR(255),

    -- --------------------------------------------------------
    -- C. Usage auditing
    -- --------------------------------------------------------

    last_used_at TIMESTAMPTZ,

    -- --------------------------------------------------------
    -- D. Primary key
    -- --------------------------------------------------------

    CONSTRAINT pk_node_credentials
        PRIMARY KEY (id),

    -- --------------------------------------------------------
    -- E. Node ownership
    -- --------------------------------------------------------

    CONSTRAINT fk_node_credentials_node
        FOREIGN KEY (node_id)
        REFERENCES nodes (id)
        ON DELETE RESTRICT,

    -- --------------------------------------------------------
    -- F. Credential uniqueness
    -- --------------------------------------------------------

    CONSTRAINT uq_node_credentials_hash
        UNIQUE (credential_hash),

    -- --------------------------------------------------------
    -- G. Credential hash validation
    -- --------------------------------------------------------

    CONSTRAINT ck_node_credentials_hash
        CHECK (
            credential_hash ~ '^[0-9a-f]{64}$'
        ),

    -- --------------------------------------------------------
    -- H. Revocation timestamp validation
    -- --------------------------------------------------------

    CONSTRAINT ck_node_credentials_revocation_time
        CHECK (
            revoked_at IS NULL
            OR revoked_at >= created_at
        ),

    -- --------------------------------------------------------
    -- I. Revocation reason consistency
    -- --------------------------------------------------------

    CONSTRAINT ck_node_credentials_revocation_reason
        CHECK (
            (
                revoked_at IS NULL
                AND revocation_reason IS NULL
            )
            OR (
                revoked_at IS NOT NULL
                AND revocation_reason IS NOT NULL
                AND BTRIM(revocation_reason) <> ''
            )
        ),

    -- --------------------------------------------------------
    -- J. Last-used timestamp validation
    -- --------------------------------------------------------

    CONSTRAINT ck_node_credentials_last_used
        CHECK (
            last_used_at IS NULL
            OR (
                last_used_at >= created_at
                AND (
                    revoked_at IS NULL
                    OR last_used_at <= revoked_at
                )
            )
        )

);
-- ============================================================
-- SECTION 5: DATABASE INDEXES
-- ============================================================

-- ------------------------------------------------------------
-- A. Node lifecycle and heartbeat queries
-- ------------------------------------------------------------

CREATE INDEX idx_nodes_status_heartbeat
    ON nodes (
        status,
        last_heartbeat_at
    );

-- ------------------------------------------------------------
-- B. Historical node metric queries
-- ------------------------------------------------------------

CREATE INDEX idx_node_metrics_node_sampled_at
    ON node_metrics (
        node_id,
        sampled_at DESC
    );

-- ------------------------------------------------------------
-- C. Historical metric retention cleanup
-- ------------------------------------------------------------

CREATE INDEX idx_node_metrics_sampled_at
    ON node_metrics (
        sampled_at
    );

-- ------------------------------------------------------------
-- D. Enrollment token expiration queries
-- ------------------------------------------------------------

CREATE INDEX idx_enrollment_tokens_expiry
    ON enrollment_tokens (
        expires_at
    );

-- ------------------------------------------------------------
-- E. Enforce one active credential per node
-- ------------------------------------------------------------

CREATE UNIQUE INDEX uq_node_credentials_active_node
    ON node_credentials (
        node_id
    )
    WHERE revoked_at IS NULL;

-- ------------------------------------------------------------
-- F. Node credential history queries
-- ------------------------------------------------------------

CREATE INDEX idx_node_credentials_node_created_at
    ON node_credentials (
        node_id,
        created_at DESC
    );

-- ============================================================
-- END OF CLOUDFORGE CORE DATABASE SCHEMA V1
-- ============================================================