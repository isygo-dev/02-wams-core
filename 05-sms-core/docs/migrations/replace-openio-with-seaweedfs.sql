-- PostgreSQL migration for StorageConfig.type.
-- Back up T_STORAGE_CONFIG and inventory OpenIO rows first.
-- Update each row's URL and access credentials to the SeaweedFS S3 endpoint,
-- access key and secret key using the current SMS configuration UI.
-- This only migrates configuration; it does not copy buckets or stored objects.

SELECT ID, TENANT, URL
FROM T_STORAGE_CONFIG
WHERE TYPE = 'OPENIO_STORAGE';

ALTER TABLE T_STORAGE_CONFIG
    ALTER COLUMN TYPE TYPE VARCHAR(32);

UPDATE T_STORAGE_CONFIG
SET TYPE = 'SEAWEEDFS'
WHERE TYPE = 'OPENIO_STORAGE';
