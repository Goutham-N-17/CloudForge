-- ============================================================
-- CLOUDFORGE DATABASE SCHEMA V4
-- Applications, Workloads and Resource Reservations
-- ============================================================


-- ============================================================
-- SECTION 1: PROJECTS
-- ============================================================

CREATE TABLE projects (

    id UUID NOT NULL,
    name VARCHAR(63) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT pk_projects
        PRIMARY KEY (id),

    CONSTRAINT uq_projects_name
        UNIQUE (name),

    CONSTRAINT ck_projects_name
        CHECK (
            name ~ '^[a-z0-9]([a-z0-9-]*[a-z0-9])?$'
        )
);


-- ============================================================
-- SECTION 2: APPLICATIONS
-- ============================================================

CREATE TABLE applications (

    id UUID NOT NULL,
    project_id UUID NOT NULL,
    name VARCHAR(63) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT pk_applications
        PRIMARY KEY (id),

    CONSTRAINT fk_applications_project
        FOREIGN KEY (project_id)
        REFERENCES projects (id)
        ON DELETE RESTRICT,

    CONSTRAINT uq_applications_project_name
        UNIQUE (project_id, name),

    CONSTRAINT ck_applications_name
        CHECK (
            name ~ '^[a-z0-9]([a-z0-9-]*[a-z0-9])?$'
        )
);


-- ============================================================
-- SECTION 3: RELEASES
--
-- Immutable container specification of an application.
-- ============================================================

CREATE TABLE releases (

    -- --------------------------------------------------------
    -- A. Identity and ownership
    -- --------------------------------------------------------

    id UUID NOT NULL,
    application_id UUID NOT NULL,
    release_number INTEGER NOT NULL,

    -- --------------------------------------------------------
    -- B. Container specification
    -- --------------------------------------------------------

    image VARCHAR(255) NOT NULL,
    cpu_millicores INTEGER NOT NULL,
    memory_mib BIGINT NOT NULL,
    host_port INTEGER,
    container_port INTEGER,

    -- --------------------------------------------------------
    -- C. Auditing
    -- --------------------------------------------------------

    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT pk_releases
        PRIMARY KEY (id),

    CONSTRAINT fk_releases_application
        FOREIGN KEY (application_id)
        REFERENCES applications (id)
        ON DELETE RESTRICT,

    CONSTRAINT uq_releases_application_number
        UNIQUE (application_id, release_number),

    CONSTRAINT ck_releases_number
        CHECK (release_number > 0),

    CONSTRAINT ck_releases_image
        CHECK (
            image ~ '^[a-zA-Z0-9][a-zA-Z0-9._:/@-]*$'
        ),

    CONSTRAINT ck_releases_resources
        CHECK (
            cpu_millicores > 0
            AND memory_mib > 0
        ),

    -- A published port always needs both sides.
    CONSTRAINT ck_releases_port
        CHECK (
            (
                host_port IS NULL
                AND container_port IS NULL
            )
            OR (
                host_port IS NOT NULL
                AND container_port IS NOT NULL
                AND host_port BETWEEN 1 AND 65535
                AND container_port BETWEEN 1 AND 65535
            )
        )
);


-- ============================================================
-- SECTION 4: DEPLOYMENTS
--
-- One accepted request to run a release.
-- ============================================================

CREATE TABLE deployments (

    id UUID NOT NULL,
    release_id UUID NOT NULL,
    idempotency_key UUID NOT NULL,
    request_fingerprint VARCHAR(64) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT pk_deployments
        PRIMARY KEY (id),

    CONSTRAINT fk_deployments_release
        FOREIGN KEY (release_id)
        REFERENCES releases (id)
        ON DELETE RESTRICT,

    CONSTRAINT uq_deployments_idempotency_key
        UNIQUE (idempotency_key),

    CONSTRAINT ck_deployments_fingerprint
        CHECK (
            request_fingerprint ~ '^[0-9a-f]{64}$'
        )
);

CREATE INDEX idx_deployments_release
    ON deployments (release_id);


-- ============================================================
-- SECTION 5: WORKLOADS
--
-- Desired and last observed state of one container.
-- ============================================================

CREATE TABLE workloads (

    -- --------------------------------------------------------
    -- A. Identity and placement
    -- --------------------------------------------------------

    id UUID NOT NULL,
    deployment_id UUID NOT NULL,
    node_id UUID NOT NULL,
    generation BIGINT NOT NULL DEFAULT 1,

    -- --------------------------------------------------------
    -- B. Desired state, owned by the Control Plane
    -- --------------------------------------------------------

    desired_state VARCHAR(20) NOT NULL,

    -- --------------------------------------------------------
    -- C. Observed state, reported by the Node Agent
    -- --------------------------------------------------------

    observed_state VARCHAR(20),
    runtime_id VARCHAR(64),
    exit_code INTEGER,
    observed_epoch BIGINT,
    observed_sequence BIGINT,
    observed_at TIMESTAMPTZ,

    -- --------------------------------------------------------
    -- D. Auditing and concurrency
    -- --------------------------------------------------------

    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT pk_workloads
        PRIMARY KEY (id),

    CONSTRAINT fk_workloads_deployment
        FOREIGN KEY (deployment_id)
        REFERENCES deployments (id)
        ON DELETE RESTRICT,

    CONSTRAINT fk_workloads_node
        FOREIGN KEY (node_id)
        REFERENCES nodes (id)
        ON DELETE RESTRICT,

    CONSTRAINT uq_workloads_deployment
        UNIQUE (deployment_id),

    -- Target of composite foreign keys, which prevent
    -- commands and reservations on a different node.
    CONSTRAINT uq_workloads_id_node
        UNIQUE (id, node_id),

    CONSTRAINT ck_workloads_generation
        CHECK (generation > 0),

    CONSTRAINT ck_workloads_desired_state
        CHECK (
            desired_state IN (
                'RUNNING',
                'STOPPED'
            )
        ),

    CONSTRAINT ck_workloads_observed_state
        CHECK (
            observed_state IN (
                'ABSENT',
                'CREATED',
                'RUNNING',
                'EXITED'
            )
        ),

    -- An observation is either complete or missing.
    CONSTRAINT ck_workloads_observation
        CHECK (
            (
                observed_state IS NULL
                AND observed_epoch IS NULL
                AND observed_sequence IS NULL
                AND observed_at IS NULL
            )
            OR (
                observed_state IS NOT NULL
                AND observed_epoch IS NOT NULL
                AND observed_epoch > 0
                AND observed_sequence IS NOT NULL
                AND observed_sequence >= 0
                AND observed_at IS NOT NULL
            )
        ),

    CONSTRAINT ck_workloads_runtime_id
        CHECK (
            (
                observed_state IS NOT NULL
                AND observed_state <> 'ABSENT'
            ) = (runtime_id IS NOT NULL)
            AND (
                runtime_id IS NULL
                OR runtime_id ~ '^[0-9a-f]{64}$'
            )
        ),

    CONSTRAINT ck_workloads_exit_code
        CHECK (
            (
                observed_state IS NOT NULL
                AND observed_state = 'EXITED'
            ) = (exit_code IS NOT NULL)
        ),

    CONSTRAINT ck_workloads_audit_time
        CHECK (
            updated_at >= created_at
            AND (
                observed_at IS NULL
                OR (
                    observed_at >= created_at
                    AND observed_at <= updated_at
                )
            )
        ),

    CONSTRAINT ck_workloads_version
        CHECK (version >= 0)
);

CREATE INDEX idx_workloads_node
    ON workloads (node_id, id);


-- ============================================================
-- SECTION 6: RESOURCE RESERVATIONS
--
-- Released rows are kept as allocation history.
-- ============================================================

CREATE TABLE resource_reservations (

    id UUID NOT NULL,
    workload_id UUID NOT NULL,
    node_id UUID NOT NULL,

    cpu_millicores INTEGER NOT NULL,
    memory_mib BIGINT NOT NULL,
    host_port INTEGER,

    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    reserved_at TIMESTAMPTZ NOT NULL,
    released_at TIMESTAMPTZ,
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT pk_resource_reservations
        PRIMARY KEY (id),

    CONSTRAINT fk_resource_reservations_workload
        FOREIGN KEY (workload_id, node_id)
        REFERENCES workloads (id, node_id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_resource_reservations_resources
        CHECK (
            cpu_millicores > 0
            AND memory_mib > 0
        ),

    CONSTRAINT ck_resource_reservations_port
        CHECK (
            host_port IS NULL
            OR host_port BETWEEN 1 AND 65535
        ),

    CONSTRAINT ck_resource_reservations_status
        CHECK (
            status IN (
                'ACTIVE',
                'RELEASED'
            )
        ),

    CONSTRAINT ck_resource_reservations_release
        CHECK (
            (
                status = 'ACTIVE'
                AND released_at IS NULL
            )
            OR (
                status = 'RELEASED'
                AND released_at IS NOT NULL
                AND released_at >= reserved_at
            )
        ),

    CONSTRAINT ck_resource_reservations_version
        CHECK (version >= 0)
);

-- A. At most one active reservation per workload

CREATE UNIQUE INDEX uq_resource_reservations_active_workload
    ON resource_reservations (workload_id)
    WHERE status = 'ACTIVE';

-- B. A published port is reserved once per node

CREATE UNIQUE INDEX uq_resource_reservations_active_port
    ON resource_reservations (node_id, host_port)
    WHERE status = 'ACTIVE'
      AND host_port IS NOT NULL;

-- C. Reserved capacity of a node

CREATE INDEX idx_resource_reservations_active_node
    ON resource_reservations (node_id)
    WHERE status = 'ACTIVE';


-- ============================================================
-- SECTION 7: WORKLOAD EVENTS
--
-- Append-only history of accepted state changes.
-- ============================================================

CREATE TABLE workload_events (

    id BIGINT GENERATED ALWAYS AS IDENTITY,
    workload_id UUID NOT NULL,
    generation BIGINT NOT NULL,
    source VARCHAR(20) NOT NULL,
    observed_state VARCHAR(20) NOT NULL,
    runtime_id VARCHAR(64),
    exit_code INTEGER,
    registration_epoch BIGINT NOT NULL,
    report_sequence BIGINT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL,

    CONSTRAINT pk_workload_events
        PRIMARY KEY (id),

    CONSTRAINT fk_workload_events_workload
        FOREIGN KEY (workload_id)
        REFERENCES workloads (id)
        ON DELETE RESTRICT,

    CONSTRAINT ck_workload_events_source
        CHECK (
            source IN (
                'STATUS_REPORT',
                'INVENTORY'
            )
        ),

    CONSTRAINT ck_workload_events_state
        CHECK (
            observed_state IN (
                'ABSENT',
                'CREATED',
                'RUNNING',
                'EXITED'
            )
        ),

    CONSTRAINT ck_workload_events_ordering
        CHECK (
            generation > 0
            AND registration_epoch > 0
            AND report_sequence >= 0
        )
);

CREATE INDEX idx_workload_events_workload
    ON workload_events (workload_id, id DESC);


-- ============================================================
-- SECTION 8: COMMAND INTEGRATION
-- ============================================================

-- A. Optional workload target on the same node

ALTER TABLE commands
    ADD COLUMN workload_id UUID;

ALTER TABLE commands
    ADD CONSTRAINT fk_commands_workload
    FOREIGN KEY (workload_id, node_id)
    REFERENCES workloads (id, node_id)
    ON DELETE RESTRICT;

-- B. Supported command types

ALTER TABLE commands
    DROP CONSTRAINT ck_commands_type;

ALTER TABLE commands
    ADD CONSTRAINT ck_commands_type
    CHECK (
        command_type IN (
            'NO_OP',
            'WORKLOAD_START',
            'WORKLOAD_STOP',
            'WORKLOAD_RESTART'
        )
    );

-- C. Workload commands always name their workload

ALTER TABLE commands
    ADD CONSTRAINT ck_commands_workload
    CHECK (
        (command_type = 'NO_OP') = (workload_id IS NULL)
    );

-- D. At most one unfinished command per workload

CREATE UNIQUE INDEX uq_commands_active_workload
    ON commands (workload_id)
    WHERE workload_id IS NOT NULL
      AND status IN (
          'PENDING',
          'CLAIMED',
          'RECONCILING'
      );

-- E. Command history of a workload

CREATE INDEX idx_commands_workload_created_at
    ON commands (
        workload_id,
        created_at DESC,
        id
    )
    WHERE workload_id IS NOT NULL;


-- ============================================================
-- SECTION 9: WORKLOAD REPORT ORDERING
-- ============================================================

ALTER TABLE nodes
    ADD COLUMN last_report_sequence BIGINT NOT NULL DEFAULT 0;

ALTER TABLE nodes
    ADD CONSTRAINT ck_nodes_report_sequence
    CHECK (last_report_sequence >= 0);

COMMENT ON COLUMN nodes.last_report_sequence IS
    'Highest accepted workload report or inventory sequence
     within the current registration epoch.';


-- ============================================================
-- END OF CLOUDFORGE DATABASE SCHEMA V4
-- ============================================================
