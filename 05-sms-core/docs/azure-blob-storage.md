# Azure Blob Storage and Azure Stack Hub in SMS

The SMS providers `AZURE_BLOB` and `AZURE_STACK` use the Azure
Blob SDK. Tenant-specific account name and shared key remain in `StorageConfig`
(`userName` and `password`). `url` is an optional per-tenant endpoint override;
when empty, the corresponding endpoint in `sms.storage.providers` is used.
The YAML defaults do not contain tenant credentials.

Azure Stack Hub requires an API version supported by that installation. SMS
resolves it in this order: the per-tenant `apiVersion` database field, then
`sms.storage.providers.azure-stack.api-version`. The version must be supported
by the configured Azure SDK. Apply
`docs/migrations/add-storage-api-version.sql` before deploying the new schema.
For public Azure Blob, an empty API version uses the SDK's latest supported
version unless one is configured in the database or YAML.

The adapter provides container and blob CRUD, listing, metadata, native blob
tags, version reads/listing where the account and API version support them, and
GET/PUT/DELETE/HEAD SAS URLs. SAS URLs are signed with the configured shared
key. They are bearer credentials and must not be logged or persisted. The
returned PUT headers include `x-ms-blob-type: BlockBlob`; `Content-Type`, when
requested, is returned for the caller but is not an Azure SAS permission.

Blob versioning is an account-level setting, not a per-container setting.
SMS therefore returns an explicit unsupported-operation error for its
per-container versioning method rather than implying it changed account
versioning. OAuth/user-delegation SAS and account-level configuration are not
implemented in this adapter.

Runtime defaults are in `01-docker/config-files/storage-service.yml` under
`sms.storage`. `presigned-url.default-expiration` applies when the request does
not specify a duration; `maximum-expiration` caps requests and cannot exceed
seven days. Endpoint, API version, S3-compatible region and path-style defaults
are per-provider settings. A non-empty value in a tenant's database config takes
precedence over the corresponding YAML default.
