# Google Cloud Storage in SMS

The SMS provider `GCS` uses the native Google Cloud Storage Java client.
Configure it with:

- **Project ID** in the username field.
- **Service account JSON key** in the password field.
- **Endpoint URL** can be set per tenant; when blank, SMS uses
  `sms.storage.providers.gcs.endpoint` from `storage-service.yml`.
- An optional storage region in `StorageConfig.region`; bucket creation defaults to
  `sms.storage.providers.gcs.default-region` when no region is configured
  (default `US`).

The password column must be widened before deploying this provider. Apply
`docs/migrations/enable-gcs-service-account-credentials.sql` to PostgreSQL first.
The migration only changes the configuration schema; it does not migrate objects.
Storage configuration responses and entity log output redact passwords; leaving the
password blank when editing keeps the currently stored credentials. Protect
service-account private keys as secrets and grant only the bucket/object IAM
permissions required by SMS.

SMS supports bucket creation/listing/deletion, object upload/download/deletion,
bulk deletion, metadata and versioning. The legacy `GET /presignedUrl` endpoint continues to return a download URL using
the configured `sms.storage.presigned-url.default-expiration` (default two
hours). The new `POST /presignedUrl`
endpoint supports V4 GET, PUT, DELETE and HEAD URLs with a caller-selected
expiration from 1 second to 7 days. PUT may bind a content type; GET may select a
generation and override response content type/disposition. Its response includes
the URL, HTTP method, expiration time and headers that the caller must send.
GCS versions are represented by their numeric object generation; version-aware
calls require bucket object versioning to be enabled.

GCS does not expose S3-style object tags. SMS stores its tags in custom object
metadata using the reserved `sms-tag-` key prefix and filters listed objects
client-side. Tag keys are normalized to lowercase and may contain only letters,
digits, underscores and hyphens. Other custom object metadata is preserved when
SMS updates tags.
