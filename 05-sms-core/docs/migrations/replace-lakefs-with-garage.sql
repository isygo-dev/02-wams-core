-- Configuration migration only; this does not copy or transform stored objects.
-- Before deploying code without LAKEFS_STORAGE:
-- 1. Back up T_STORAGE_CONFIG and inventory all LAKEFS_STORAGE rows.
-- 2. Update each row's URL and access credentials to its Garage endpoint/key pair
--    using the currently deployed SMS configuration UI.
-- 3. Confirm that the Garage buckets/objects are available independently.
-- Then run the UPDATE below once, before starting the new application version.

SELECT ID, TENANT, URL
FROM T_STORAGE_CONFIG
WHERE TYPE = 'LAKEFS_STORAGE';

UPDATE T_STORAGE_CONFIG
SET TYPE = 'GARAGE'
WHERE TYPE = 'LAKEFS_STORAGE';
