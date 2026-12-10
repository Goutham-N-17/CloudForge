-- ============================================================
-- CloudForge Database Migration V3
-- Preserve original command availability for idempotency
-- ============================================================

-- Prevent concurrent command modifications during migration.

LOCK TABLE commands IN ACCESS EXCLUSIVE MODE;

-- Historical commands with allocated attempts may have
-- modified their original availability through retries.
--
-- Fail safely rather than fabricate original parameters.

DO $$
BEGIN

    IF EXISTS (
        SELECT 1
        FROM commands
        WHERE attempt_count > 0
    ) THEN

        RAISE EXCEPTION
            'Cannot reconstruct original command availability';

    END IF;

END
$$;

-- ============================================================
-- A. Add original availability column
-- ============================================================

ALTER TABLE commands
    ADD COLUMN initial_available_at TIMESTAMPTZ;

-- Commands without allocated attempts retain their
-- original availability.

UPDATE commands
SET initial_available_at = available_at;

-- ============================================================
-- B. Enforce mandatory original availability
-- ============================================================

ALTER TABLE commands
    ALTER COLUMN initial_available_at SET NOT NULL;

-- ============================================================
-- C. Validate original scheduling boundaries
-- ============================================================

ALTER TABLE commands
    ADD CONSTRAINT ck_commands_initial_availability
    CHECK (
        initial_available_at >= created_at
        AND initial_available_at < expires_at
        AND available_at >= initial_available_at
    );

-- ============================================================
-- D. Document column semantics
-- ============================================================

COMMENT ON COLUMN commands.initial_available_at IS
    'Original execution availability assigned at creation.
     Preserved across retries for exact idempotency comparison.';