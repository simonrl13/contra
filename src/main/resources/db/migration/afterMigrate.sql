-- Flyway callback: runs after every migrate (so on every app start), as the schema owner.
-- It keeps the application's database role in line with this file:
--   1. creates the role if it doesn't exist yet, and sets its password from the configuration
--      (so a changed secret is picked up on the next start);
--   2. takes away every table privilege, then grants back only the DML the code needs.
-- Everything is idempotent. On PostgreSQL Flyway runs a script in one transaction by default, so other
-- sessions shouldn't see the role between the REVOKE and the GRANTs.
--
-- app_user and app_password are Flyway placeholders (dollar sign, braces), filled from
-- spring.flyway.placeholders, that is from DB_USERNAME and DB_PASSWORD. This file contains no secret.
-- Don't write a placeholder inside a comment: Flyway would replace it there too.

DO $do$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '${app_user}') THEN
        EXECUTE format('CREATE ROLE %I', '${app_user}');
    END IF;
    -- The password must not contain a single quote (the generated ones don't; see docs/aws.md).
    -- Dollar-quoting would allow it, but Flyway doesn't replace a placeholder right after a '$'.
    EXECUTE format('ALTER ROLE %I WITH LOGIN PASSWORD %L', '${app_user}', '${app_password}');
END
$do$;

-- Start from zero on every run: removing a grant from this file removes it from the database.
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM ${app_user};

GRANT USAGE ON SCHEMA public TO ${app_user};
-- Balances change (and SELECT ... FOR NO KEY UPDATE needs UPDATE), accounts are never deleted.
GRANT SELECT, INSERT, UPDATE ON accounts TO ${app_user};
-- Append-only: a transfer or a ledger entry, once written, can't be changed or deleted by the app.
GRANT SELECT, INSERT ON transfers, ledger_entries TO ${app_user};
-- Nothing else: no access to flyway_schema_history, no CREATE on the schema (PostgreSQL 15+ default),
-- and as a non-owner the role can't ALTER or DROP any table.
