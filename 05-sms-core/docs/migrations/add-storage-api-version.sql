-- PostgreSQL schema migration for per-configuration Azure Stack Hub REST API versions.
-- Back up T_STORAGE_CONFIG before running this statement.

ALTER TABLE T_STORAGE_CONFIG
    ADD COLUMN IF NOT EXISTS API_VERSION VARCHAR(32);
