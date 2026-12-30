# Presigned object URLs

The existing `GET /api/v1/private/storage/presignedUrl` route remains unchanged
and returns the legacy two-hour GET URL as a string.

Use the new `POST /api/v1/private/storage/presignedUrl` route to choose the HTTP
method and signing options. Tenant, bucket, path and file name remain query
parameters; the JSON body contains the signing options:

```json
{
  "method": "PUT",
  "expirationSeconds": 900,
  "contentType": "application/octet-stream"
}
```

The response contains `url`, `method`, `expiresAt` and `requiredHeaders`.
Callers must use the returned method and send all required headers exactly as
returned. The default and maximum expiration are configurable under
`sms.storage.presigned-url` in `storage-service.yml`; the maximum remains capped
at seven days. GET supports `versionId`, `responseContentType` and
`responseContentDisposition`; PUT supports `contentType`. DELETE and HEAD support
`versionId`. Expiration is bounded to 1–604800 seconds. Invalid combinations are
rejected instead of being silently ignored.

GCS, Azure Blob/Azure Stack, and the shared AWS SDK S3 adapter (Amazon S3, IBM
COS, Garage and SeaweedFS) implement these options. The Azure SAS token grants
the minimum available service permission for the requested method; Azure SAS
permissions are not a strict HTTP-method allowlist. Other adapters retain the
legacy default GET behavior; requests needing options they do not implement fail explicitly. Signed
URLs are bearer credentials: do not log,
persist, or expose them beyond their intended recipient, and choose the shortest
practical expiration.

Multipart part URL requests may include `expirationSeconds` (1–604800). SMS uses
the configured default when the field is omitted and caps the requested value
at `sms.storage.presigned-url.maximum-expiration`. The response `expiresAt`
reflects the effective duration. Callers managing upload sessions should request
an expiration no later than their own session deadline.

Tenant credentials and endpoints remain in the storage configuration database.
Provider defaults such as endpoint, region, and S3 path-style addressing can be
set in `sms.storage.providers`; a non-empty tenant value takes precedence.
Amazon S3 uses the AWS SDK's regional endpoint when both tenant and YAML endpoint
are blank. Configure a region matching the bucket; IBM COS requires its regional
service endpoint and matching signing region.
