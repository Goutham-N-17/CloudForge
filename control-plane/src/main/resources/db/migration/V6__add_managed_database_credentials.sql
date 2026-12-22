-- ============================================================
-- CLOUDFORGE DATABASE SCHEMA V6
-- Credentials of Managed Databases
--
-- A password is generated, set on the managed server and returned
-- once. It is never stored: only the time of the last issue is
-- kept, so an operator can see whether and when credentials were
-- issued or rotated.
-- ============================================================

ALTER TABLE managed_databases
    ADD COLUMN credentials_issued_at TIMESTAMPTZ;

-- Credentials exist only for a database that became ready, and
-- never before it did.
ALTER TABLE managed_databases
    ADD CONSTRAINT ck_managed_databases_credentials
        CHECK (
            credentials_issued_at IS NULL
            OR (
                ready_at IS NOT NULL
                AND credentials_issued_at >= ready_at
            )
        );
