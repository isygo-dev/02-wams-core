-- PostgreSQL schema migration for Google Cloud service account JSON credentials.
-- Back up T_STORAGE_CONFIG before running this statement.
-- The widened column is also used by other SMS storage provider secrets.

ALTER TABLE T_STORAGE_CONFIG
    ALTER COLUMN PASSWORD TYPE VARCHAR(8192);
