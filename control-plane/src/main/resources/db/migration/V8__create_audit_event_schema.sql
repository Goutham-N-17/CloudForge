-- ============================================================
-- CLOUDFORGE DATABASE SCHEMA V8
-- Audit Events
--
-- One row per request that tried to issue or revoke a project
-- token, create or delete a managed database, or issue its
-- credentials: who asked, for which project and resource, and
-- whether it succeeded, was denied or failed with which error
-- code. A row never holds a token, a password, a request body or
-- a message. Rows are deleted after the configured retention.
-- ============================================================

CREATE TABLE audit_events (

    id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,

    -- Request ID of the Control Plane, also in its log lines.
    request_id VARCHAR(64) NOT NULL,

    -- OPERATOR, or PROJECT_TOKEN with the ID of that token.
    actor_type VARCHAR(16) NOT NULL,
    actor_id UUID,

    -- Name, not reference: the event outlives the project.
    project_name VARCHAR(63) NOT NULL,

    action VARCHAR(32) NOT NULL,
    resource_id UUID,
    outcome VARCHAR(16) NOT NULL,

    -- Error code of the answer; none for a success.
    reason VARCHAR(64),

    CONSTRAINT pk_audit_events
        PRIMARY KEY (id),

    CONSTRAINT ck_audit_events_request_id
        CHECK (request_id ~ '^[A-Za-z0-9][A-Za-z0-9._:-]{7,63}$'),

    CONSTRAINT ck_audit_events_actor
        CHECK (
            (actor_type = 'OPERATOR' AND actor_id IS NULL)
            OR (actor_type = 'PROJECT_TOKEN' AND actor_id IS NOT NULL)
        ),

    CONSTRAINT ck_audit_events_project_name
        CHECK (
            project_name ~ '^[a-z0-9]([a-z0-9-]*[a-z0-9])?$'
            AND char_length(project_name) <= 63
        ),

    CONSTRAINT ck_audit_events_action
        CHECK (action IN (
            'PROJECT_TOKEN_ISSUE',
            'PROJECT_TOKEN_REVOKE',
            'DATABASE_CREATE',
            'DATABASE_DELETE',
            'DATABASE_CREDENTIALS_ISSUE'
        )),

    CONSTRAINT ck_audit_events_outcome
        CHECK (outcome IN ('SUCCEEDED', 'DENIED', 'FAILED')),

    CONSTRAINT ck_audit_events_reason
        CHECK (
            (outcome = 'SUCCEEDED' AND reason IS NULL)
            OR (
                outcome <> 'SUCCEEDED'
                AND reason IS NOT NULL
                AND reason ~ '^[A-Z][A-Z0-9_]{0,63}$'
            )
        )
);

-- Pages from the newest event, and deletion after the retention.
CREATE INDEX ix_audit_events_occurred
    ON audit_events (occurred_at, id);

CREATE INDEX ix_audit_events_project
    ON audit_events (project_name, occurred_at, id);
