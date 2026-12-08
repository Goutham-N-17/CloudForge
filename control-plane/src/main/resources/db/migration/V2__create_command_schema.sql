-- ============================================================
-- CLOUDFORGE DATABASE SCHEMA V2
-- Durable Command Engine
-- ============================================================

-- ============================================================
-- SECTION 1: COMMANDS
-- ============================================================

CREATE TABLE commands (

    -- A. Identity and ownership

    id UUID NOT NULL,

    node_id UUID NOT NULL,

    command_type VARCHAR(50) NOT NULL,

    payload JSONB NOT NULL,

    payload_version INTEGER NOT NULL DEFAULT 1,

    idempotency_key UUID NOT NULL,

    -- B. Lifecycle and execution policy

    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',

    priority INTEGER NOT NULL DEFAULT 0,

    attempt_count INTEGER NOT NULL DEFAULT 0,

    max_attempts INTEGER NOT NULL DEFAULT 3,

    -- C. Scheduling and expiration

    available_at TIMESTAMPTZ NOT NULL,

    expires_at TIMESTAMPTZ NOT NULL,

    completed_at TIMESTAMPTZ,

    -- D. Auditing and concurrency

    created_at TIMESTAMPTZ NOT NULL,

    updated_at TIMESTAMPTZ NOT NULL,

    version BIGINT NOT NULL DEFAULT 0,

    -- E. Primary key

    CONSTRAINT pk_commands
        PRIMARY KEY (id),

    -- F. Node ownership

    CONSTRAINT fk_commands_node
        FOREIGN KEY (node_id)
        REFERENCES nodes (id)
        ON DELETE RESTRICT,

    -- G. Idempotency protection

    CONSTRAINT uq_commands_idempotency_key
        UNIQUE (idempotency_key),

    -- H. Supported command types

    CONSTRAINT ck_commands_type
        CHECK (
            command_type IN (
                'NO_OP'
            )
        ),

    -- I. Payload validation

    CONSTRAINT ck_commands_payload
        CHECK (
            jsonb_typeof(payload) = 'object'
        ),

    CONSTRAINT ck_commands_payload_version
        CHECK (
            payload_version = 1
        ),

    -- J. Lifecycle validation

    CONSTRAINT ck_commands_status
        CHECK (
            status IN (
                'PENDING',
                'CLAIMED',
                'SUCCEEDED',
                'FAILED',
                'RECONCILING',
                'CANCELLED',
                'EXPIRED'
            )
        ),

    -- K. Priority validation

    CONSTRAINT ck_commands_priority
        CHECK (
            priority BETWEEN 0 AND 100
        ),

    -- L. Attempt limits

    CONSTRAINT ck_commands_max_attempts
        CHECK (
            max_attempts BETWEEN 1 AND 10
        ),

    CONSTRAINT ck_commands_attempt_count
        CHECK (
            attempt_count BETWEEN 0 AND max_attempts
        ),

    CONSTRAINT ck_commands_pending_attempts
        CHECK (
            status <> 'PENDING'
            OR attempt_count < max_attempts
        ),

    CONSTRAINT ck_commands_execution_attempts
        CHECK (
            status NOT IN (
                'CLAIMED',
                'SUCCEEDED',
                'RECONCILING'
            )
            OR attempt_count > 0
        ),

    -- M. Scheduling timestamps

    CONSTRAINT ck_commands_availability
        CHECK (
            available_at >= created_at
            AND available_at < expires_at
        ),

    CONSTRAINT ck_commands_expiration
        CHECK (
            expires_at > created_at
        ),

    -- N. Terminal state consistency

    CONSTRAINT ck_commands_completion
        CHECK (
            (
                status IN (
                    'SUCCEEDED',
                    'FAILED',
                    'CANCELLED',
                    'EXPIRED'
                )
                AND completed_at IS NOT NULL
            )
            OR (
                status IN (
                    'PENDING',
                    'CLAIMED',
                    'RECONCILING'
                )
                AND completed_at IS NULL
            )
        ),

    -- O. Audit timestamp validation

    CONSTRAINT ck_commands_audit_time
        CHECK (
            updated_at >= created_at
            AND (
                completed_at IS NULL
                OR (
                    completed_at >= created_at
                    AND completed_at <= updated_at
                )
            )
        ),

    -- P. Optimistic locking

    CONSTRAINT ck_commands_version
        CHECK (
            version >= 0
        )

);


-- ============================================================
-- SECTION 2: COMMAND ATTEMPTS
-- ============================================================

CREATE TABLE command_attempts (

    -- A. Identity and parent relationship

    id UUID NOT NULL,

    command_id UUID NOT NULL,

    attempt_number INTEGER NOT NULL,

    registration_epoch BIGINT NOT NULL,

    -- B. Execution lease

    lease_token_hash VARCHAR(64) NOT NULL,

    status VARCHAR(20) NOT NULL DEFAULT 'CLAIMED',

    claimed_at TIMESTAMPTZ NOT NULL,

    lease_expires_at TIMESTAMPTZ NOT NULL,

    finished_at TIMESTAMPTZ,

    -- C. Execution result

    result JSONB,

    error_code VARCHAR(100),

    error_message VARCHAR(1024),

    -- D. Auditing and concurrency

    updated_at TIMESTAMPTZ NOT NULL,

    version BIGINT NOT NULL DEFAULT 0,

    -- E. Primary key

    CONSTRAINT pk_command_attempts
        PRIMARY KEY (id),

    -- F. Command ownership

    CONSTRAINT fk_command_attempts_command
        FOREIGN KEY (command_id)
        REFERENCES commands (id)
        ON DELETE RESTRICT,

    -- G. Attempt uniqueness

    CONSTRAINT uq_command_attempts_number
        UNIQUE (
            command_id,
            attempt_number
        ),

    -- H. Lease token uniqueness

    CONSTRAINT uq_command_attempts_lease_token
        UNIQUE (lease_token_hash),

    -- I. Attempt number validation

    CONSTRAINT ck_command_attempts_number
        CHECK (
            attempt_number BETWEEN 1 AND 10
        ),

    -- J. Registration epoch validation

    CONSTRAINT ck_command_attempts_epoch
        CHECK (
            registration_epoch > 0
        ),

    -- K. Lease token hash validation

    CONSTRAINT ck_command_attempts_token_hash
        CHECK (
            lease_token_hash ~ '^[0-9a-f]{64}$'
        ),

    -- L. Attempt lifecycle validation

    CONSTRAINT ck_command_attempts_status
        CHECK (
            status IN (
                'CLAIMED',
                'SUCCEEDED',
                'FAILED',
                'LEASE_EXPIRED',
                'CANCELLED'
            )
        ),

    -- M. Lease timestamp validation

    CONSTRAINT ck_command_attempts_lease_time
        CHECK (
            lease_expires_at > claimed_at
        ),

    -- N. Completion consistency

    CONSTRAINT ck_command_attempts_completion
        CHECK (
            (
                status = 'CLAIMED'
                AND finished_at IS NULL
            )
            OR (
                status IN (
                    'SUCCEEDED',
                    'FAILED',
                    'LEASE_EXPIRED',
                    'CANCELLED'
                )
                AND finished_at IS NOT NULL
            )
        ),

    -- O. Result structure

    CONSTRAINT ck_command_attempts_result
        CHECK (
            result IS NULL
            OR jsonb_typeof(result) = 'object'
        ),

    -- P. Error text validation

    CONSTRAINT ck_command_attempts_error_code
        CHECK (
            error_code IS NULL
            OR BTRIM(error_code) <> ''
        ),

    CONSTRAINT ck_command_attempts_error_message
        CHECK (
            error_message IS NULL
            OR (
                error_code IS NOT NULL
                AND BTRIM(error_message) <> ''
            )
        ),

    -- Q. Result and status consistency

    CONSTRAINT ck_command_attempts_outcome
        CHECK (
            (
                status = 'CLAIMED'
                AND result IS NULL
                AND error_code IS NULL
                AND error_message IS NULL
            )
            OR (
                status = 'SUCCEEDED'
                AND result IS NOT NULL
                AND error_code IS NULL
                AND error_message IS NULL
            )
            OR (
                status = 'FAILED'
                AND error_code IS NOT NULL
            )
            OR (
                status IN (
                    'LEASE_EXPIRED',
                    'CANCELLED'
                )
                AND result IS NULL
            )
        ),

    -- R. Accepted result must precede lease expiry

    CONSTRAINT ck_command_attempts_result_time
        CHECK (
            status NOT IN (
                'SUCCEEDED',
                'FAILED'
            )
            OR finished_at < lease_expires_at
        ),

    -- S. Expired lease consistency

    CONSTRAINT ck_command_attempts_expired_time
        CHECK (
            status <> 'LEASE_EXPIRED'
            OR finished_at >= lease_expires_at
        ),

    -- T. Audit timestamp validation

    CONSTRAINT ck_command_attempts_audit_time
        CHECK (
            updated_at >= claimed_at
            AND (
                finished_at IS NULL
                OR (
                    finished_at >= claimed_at
                    AND finished_at <= updated_at
                )
            )
        ),

    -- U. Optimistic locking

    CONSTRAINT ck_command_attempts_version
        CHECK (
            version >= 0
        )

);


-- ============================================================
-- SECTION 3: COMMAND INDEXES
-- ============================================================

-- A. Agent command polling

CREATE INDEX idx_commands_pending_poll
    ON commands (
        node_id,
        priority DESC,
        created_at ASC,
        id ASC
    )
    WHERE status = 'PENDING';


-- B. Pending command expiration

CREATE INDEX idx_commands_pending_expiry
    ON commands (
        expires_at,
        id
    )
    WHERE status = 'PENDING';


-- C. Node command history

CREATE INDEX idx_commands_node_created_at
    ON commands (
        node_id,
        created_at DESC,
        id
    );


-- D. Reconciliation processing

CREATE INDEX idx_commands_reconciling
    ON commands (
        updated_at,
        id
    )
    WHERE status = 'RECONCILING';


-- ============================================================
-- SECTION 4: COMMAND ATTEMPT INDEXES
-- ============================================================

-- A. At most one active attempt per command

CREATE UNIQUE INDEX uq_command_attempts_active
    ON command_attempts (
        command_id
    )
    WHERE status = 'CLAIMED';


-- B. Expired execution lease processing

CREATE INDEX idx_command_attempts_lease_expiry
    ON command_attempts (
        lease_expires_at,
        id
    )
    WHERE status = 'CLAIMED';


-- ============================================================
-- END OF CLOUDFORGE DATABASE SCHEMA V2
-- ============================================================