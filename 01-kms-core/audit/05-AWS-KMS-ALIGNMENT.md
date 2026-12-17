# 05 — AWS KMS Comparison and Alignment Backlog

Complements files 01-04. Story ids continue after US-KMS-034 (range **US-KMS-040 … 054**). Defect fixes already covered in 03 are referenced, not repeated.

Caveat: AWS KMS behaviour and limits below come from my knowledge of the public AWS documentation, not from a live lookup in this session. Numeric limits (marked †) must be re-checked against the current AWS docs before implementation.

Alignment principle (from the audit brief): align where it gives WAMS **client predictability** (same semantics as the model WAMS is inspired by, so developers and SDK-style wrappers behave as expected) or **security value**; do not copy AWS-only machinery with no WAMS consumer.

### Status

| Story | Status |
|---|---|
| US-KMS-040 | IMPLEMENTED — confirmed (partial) |
| US-KMS-041 | IMPLEMENTED — confirmed (partial) — default window configurable, default 30 days; failed use of a pending-deletion key is audited as KeyUnavailable and logged USE_OF_PENDING_DELETION_KEY; no e-mail. Awaiting confirmation |
| US-KMS-042 | IMPLEMENTED — confirmed |
| US-KMS-043 | IMPLEMENTED — confirmed (partial) — decrypt without keyId for v2 envelopes; no `encryptionAlgorithm` in responses, no authorization. Awaiting confirmation |
| US-KMS-044 | IMPLEMENTED — confirmed (partial) |
| US-KMS-046 | IMPLEMENTED — confirmed (partial) |
| US-KMS-047 | IMPLEMENTED — confirmed (partial) |
| US-KMS-048 | DEFERRED (D-08) |
| US-KMS-049 | IMPLEMENTED — confirmed (partial) |
| US-KMS-050 | IMPLEMENTED — confirmed (partial) |
| US-KMS-051 | IMPLEMENTED — confirmed (partial) |
| US-KMS-052 | DEFERRED (D-08) |
| US-KMS-053 | IMPLEMENTED — confirmed — `keySpec` (AES_128/AES_256) and `numberOfBytes` accepted next to `keySize`; at most one selector. Awaiting confirmation |

(US-KMS-045 intentionally unused.)

---

## 1. Comparison matrix

Legend: ✅ aligned · ⚠️ implemented but diverges or defective · ❌ missing · ➖ deliberately not aligned.

### 1.1 Key model

| Area | AWS KMS | WAMS KMS today | Status | Action |
|---|---|---|---|---|
| Key specs | SYMMETRIC_DEFAULT, RSA 2048/3072/4096, ECC P-256/384/521/secp256k1, HMAC 224-512, SM2 (+ newer PQ specs) | Same list in `IEnumKeySpec` (SM2 declared but throws) | ✅ | Hide SM2 until supported (gap analysis) |
| Key usage | ENCRYPT_DECRYPT, SIGN_VERIFY, GENERATE_VERIFY_MAC, KEY_AGREEMENT | First three; spec/usage compatibility validated in `KmsKey.validateBeforeSave` | ✅ | KEY_AGREEMENT: ➖ |
| Immutable spec/usage | Cannot change after creation | Not updatable through the API | ✅ | — |
| Key states | Creating, Enabled, Disabled, PendingDeletion, PendingImport, PendingReplicaDeletion, Unavailable, Updating | Enum has ENABLED, DISABLED, PENDING_DELETION, CREATING, UPDATING, PENDING_IMPORT, PENDING_REPLICA_DELETION; no service sets CREATING/UPDATING | ⚠️ | Remove unused states or implement (US-KMS-033/015) |
| Key identifiers | key id, key ARN, alias name, alias ARN accepted by all operations | key id, `wrn:` (last segment only), `alias:<name>` | ⚠️ | US-KMS-040 |
| Aliases | `alias/<name>`, regex-validated, many per key, no "primary", `alias/aws/*` reserved | free-form name, `primaryKey` flag, `alias:` prefix in resolver | ⚠️ | US-KMS-040 (and US-KMS-018) |
| Tags | Up to 50 per key, key ≤128, value ≤256†, TagResource is an upsert | Unlimited, duplicate → DB error (CR-033) | ⚠️ | US-KMS-044 |
| Description | ≤ 8192 chars† | Column size per `SchemaConstantSize.DESCRIPTION` | ⚠️ | US-KMS-044 |
| Key manager flag | `KeyManager`: AWS / CUSTOMER | `keyManager` "WAMS"/"CUSTOMER" in create response only | ⚠️ | US-KMS-047 |
| Service-owned keys | AWS managed keys (`alias/aws/<service>`) created on demand per account | None: every service must create its own keys | ❌ | US-KMS-049 |

### 1.2 Lifecycle

| Area | AWS KMS | WAMS KMS today | Status | Action |
|---|---|---|---|---|
| Deletion window | 7–30 days, **default 30**† | 7–30, default **7** | ⚠️ | US-KMS-041 |
| Pending deletion | Key unusable; `KMSInvalidStateException`/`KeyUnavailable`; cancel → **Disabled** | Unusable (`isEnabled` false); cancel → DISABLED | ✅ | Error taxonomy (US-KMS-044); no state guard on re-schedule (CR-025 → US-KMS-015) |
| Deletion safety | Recommends disabling first; monitor attempts to use a pending-deletion key | No alert on attempted use | ❌ | US-KMS-041 |
| Automatic rotation | **Symmetric encryption keys only**; period 90–2560 days, default 365†; same key id; all old material kept for decryption; next rotation scheduled one period after enabling | Any spec can rotate; any period ≥1; enabling triggers an immediate rotation; job NPE on null period (CR-024) | ⚠️ | US-KMS-042 (+ US-KMS-014) |
| On-demand rotation | `RotateKeyOnDemand`, quota 10 per key†, `ListKeyRotations` | `rotateKey` exists; `listKeyRotations` lists versions | ⚠️ | US-KMS-042 |
| Per-version enable/disable | **Not offered** (material versions are not user-toggleable) | `enable/disableKeyVersion` | ➖ extension | Keep (useful for incident response) but with guards (US-KMS-015) |
| Imported key material | Wrapping key spec RSA 2048/3072/4096; wrapping algorithms RSAES_OAEP_SHA_256 and RSA_AES_KEY_WRAP_SHA_256 (needed for asymmetric/large material); parameters valid 24 h†; expiration model; re-import of same material | RSA 2048 only, direct OAEP (cannot wrap PKCS#8 private keys), 24 h token; flow broken (CR-001, CR-021) | ⚠️ | US-KMS-012 first, then US-KMS-052 |
| Key expiry | Only for imported material (`KEY_MATERIAL_EXPIRES`) | Stored, not enforced, no notification (CR-027) | ⚠️ | US-KMS-017 |
| Multi-Region keys | `mrk-` keys replicated across regions | Replica row in same DB, unusable (CR-032) | ➖ | US-KMS-033 (hide) |
| Custom key store (CloudHSM/XKS) | Real HSM cluster / external proxy | In-memory simulation (CR-065) | ➖ | US-KMS-030 abstraction only |

### 1.3 Cryptographic API

| Operation | AWS KMS | WAMS KMS today | Status | Action |
|---|---|---|---|---|
| Encrypt | Plaintext ≤ 4096 bytes†; returns KeyId, CiphertextBlob, EncryptionAlgorithm; encryption context = AAD | No size limit; no algorithm in response; AAD encoding ambiguous (CR-011) | ⚠️ | US-KMS-044, US-KMS-043, US-KMS-022 |
| Decrypt | **KeyId optional for symmetric keys** (ciphertext embeds key id); required for asymmetric | `keyId` mandatory; version found by `\0` scan (CR-030) | ⚠️ | US-KMS-043 (on envelope v2) |
| ReEncrypt | Source/destination key, contexts, algorithms | Not implemented | ❌ | US-KMS-019 |
| GenerateDataKey / WithoutPlaintext | `KeySpec` AES_128/AES_256 **or** `NumberOfBytes` 1–1024† | `keySize` bits 128/192/256, not version-aware, no envelope | ⚠️ | US-KMS-011, US-KMS-020, US-KMS-053 |
| GenerateDataKeyPair / WithoutPlaintext | Returns PrivateKeyPlaintext, PrivateKeyCiphertextBlob, PublicKey, KeyPairSpec | EC broken; no plaintext private key (CR-023) | ⚠️ | US-KMS-021 |
| GenerateRandom | 1–1024 bytes† | Unbounded (CR-008) | ⚠️ | US-KMS-009 |
| Sign | `MessageType` RAW (≤4096 bytes†) or DIGEST | RAW only, first-material key (CR-020) | ⚠️ | US-KMS-011, US-KMS-048 |
| Verify | Invalid signature → `KMSInvalidSignatureException` | Returns `valid=false` (HTTP 200) | ➖ extension | Keep; document |
| GenerateMac / VerifyMac | HMAC_SHA_224…512 | Same algorithms; version-unaware | ⚠️ | US-KMS-011 |
| GetPublicKey | Returns PublicKey, KeySpec, KeyUsage, EncryptionAlgorithms/SigningAlgorithms | Empty array (CR-022) | ❌ (stub) | US-KMS-013, US-KMS-047 |
| DescribeKey | Includes algorithm lists, KeyManager, DeletionDate, ValidTo, ExpirationModel, MultiRegion info | Subset; no algorithm lists | ⚠️ | US-KMS-047 |
| ListKeys | Minimal entries (KeyId, KeyArn); `Limit` ≤1000, `Marker`/`NextMarker`/`Truncated` | Full detail per entry, page-number token (CR-029, CR-051) | ⚠️ | US-KMS-027 + US-KMS-047 |
| Key derivation / ECDH (`DeriveSharedSecret`) | KEY_AGREEMENT keys | None | ➖ | Not recommended |

### 1.4 Authorization and governance

| Area | AWS KMS | WAMS KMS today | Status | Action |
|---|---|---|---|---|
| Key policy | Mandatory resource policy per key; default policy; lock-out safety check | Policy stored, lock-out check at write only; never evaluated (CR-004) | ❌ (enforcement) | US-KMS-006 |
| Policy conditions | `kms:EncryptionContext:*`, `kms:EncryptionContextKeys`, `kms:CallerAccount`, `kms:ViaService`, etc. | None | ❌ | US-KMS-046 |
| IAM identity policies | Combined with key policy | `ApiPermission` model unused | ❌ | US-KMS-006 / IAM integration |
| Grants | Operations whitelist, **constraints** `EncryptionContextEquals/Subset`, retiring principal, grant tokens, RetireGrant/RevokeGrant/ListGrants/ListRetirableGrants | CRUD only, not evaluated, constraints stored not enforced, retirable listing bug (CR-013) | ⚠️ | US-KMS-006, US-KMS-046 |
| Cross-account use | Key policy can name other accounts | Not supported (tenant-scoped lookups) | ➖ | Not recommended now (would weaken tenant isolation) |
| Audit (CloudTrail) | Every call, success and failure, with error code, request id, caller, encryption context; automatic-rotation and deletion events | Success only, from controller (CR-009) | ⚠️ | US-KMS-010 then US-KMS-051 |
| Quotas / throttling | Per-account request-rate quotas and resource quotas, `ThrottlingException`/`LimitExceededException` | None | ❌ | US-KMS-050 |
| Error model | Typed errors: NotFound, Disabled, KeyUnavailable, InvalidKeyUsage, InvalidCiphertext, IncorrectKey, InvalidGrantId, KMSInvalidState, AlreadyExists, LimitExceeded, Throttling | Many exception classes, but wrapping hides types (CR-030) and mapping is not documented | ⚠️ | US-KMS-044 |
| Consistency | Eventually consistent for policy/grant/alias changes (grant tokens bridge it) | Stronger intent but stale caches (CR-040) | ⚠️ | US-KMS-005 (no grant tokens needed) |

---

## 2. Alignment user stories

All stories assume the Phase 1-2 stories of file 03 are done unless stated. API changes are additive; deprecated forms keep working for one release.

# Phase A — Semantics and API parity

**US-KMS-040 — AWS-style key identifiers and alias naming**

- Priority: MEDIUM
- Category: Feature
- Current situation: `DataKeyService#resolveKeyId` accepts `wrn:` (last `:` segment, unvalidated) and `alias:<name>`; alias names are free-form; one alias is flagged "primary" (CR-028, CR-061).
- User story: As a developer used to AWS KMS, I want to pass a key id, key WRN, `alias/<name>` or alias WRN anywhere a key is expected, so that integrations behave predictably.
- Functional requirements:
  - Resolver accepts: key id (UUID), key WRN, alias name `alias/<name>`, alias WRN; legacy `alias:<name>` still accepted (deprecated).
  - Alias name regex `^alias/[a-zA-Z0-9/_-]{1,250}$`†; prefix `alias/wams/` reserved for service-managed keys (US-KMS-049); uniqueness per tenant; many aliases per key.
  - WRN validated with `WrnBuilder` (tenant must equal the caller's tenant, resource type `key` or `alias`).
  - `primaryKeyAlias` kept as a derived display field only.
- Technical implementation suggestions:
  - New `KeyIdResolver` (replaces `DataKeyService#resolveKeyId`, see US-KMS-031), `KeyManagementService#createAlias/updateAlias`, `KmsAliasRepository`, `WrnBuilder`; data migration: prefix existing alias names with `alias/` (scripted, reversible) while the resolver still matches legacy names.
  - Dependencies: US-KMS-018, US-KMS-005.
- Acceptance criteria:
  - Given alias `alias/payments`, when `describeKey("alias/payments")` is called, then the target key is returned.
  - Given a WRN from another tenant, when used as key id, then HTTP 404 (not resolved).
  - Given alias `alias/wams/ims` requested by a tenant admin, when created, then HTTP 400 (reserved).
- Estimated complexity: M
- Status: IMPLEMENTED — confirmed (partial). `DataKeyService#resolveKeyId` accepts key id, key WRN (`key/<id>`, tenant checked: another tenant → KeyNotFound), `alias/<name>`, alias WRN and legacy `alias:<name>`; `alias/<name>` also matches a legacy alias stored without prefix. Prefix `alias/wams/` reserved at creation; `app.kms.alias.require-prefix` (default false) enforces `alias/` on new aliases. Not done: data migration of existing names, `KeyIdResolver` extraction (US-031), WRN-resolution in services other than the controller path.

**US-KMS-041 — AWS-aligned deletion semantics**

- Priority: MEDIUM
- Category: Feature
- Current situation: default pending window is 7 days (`MIN_DELETION_WINDOW_DAYS` used as default); no alert on use of a pending-deletion key; repeated scheduling resets the window (CR-025).
- User story: As a security officer, I want the safe AWS defaults for key deletion and visibility on attempts to use a key about to be destroyed, so that accidental deletions are caught during the waiting period.
- Functional requirements:
  - Default window 30 days when not provided (**decision D-02**: applies to new schedules only; keys already pending keep their date); range 7–30 (configurable bounds).
  - Any crypto call on a `PENDING_DELETION` key fails with a dedicated `KeyUnavailable` error (US-KMS-044) and writes an audit row flagged `USE_OF_PENDING_DELETION_KEY`; a counter metric is exposed so operators can alarm on it.
  - Scheduling deletion of a key already pending returns 409 and the response of `DescribeKey` always shows `deletionDate`.
  - Optional email to the tenant admins when deletion is scheduled/cancelled (through the existing MMS client).
- Technical implementation suggestions:
  - `KeyManagementService#scheduleKeyDeletion` (default), `KeyStateMachine` check (US-KMS-015), audit aspect (US-KMS-010) for the flagged outcome, `KeyExpiryNotificationService` pattern for mail.
  - Dependencies: US-KMS-010, US-KMS-015.
- Status: IMPLEMENTED — confirmed (partial). `KeyManagementService` default window is now `app.kms.deletion.default-window-days`, **default 30** as in D-02 (new schedules only; at the user's request `KeyManagementServiceTest#scheduleDeletion` was updated from 7 to 30); the 7–30 bounds are unchanged; "already pending → refused" exists since US-KMS-015. **Not done:** dedicated `KeyUnavailable` error and `USE_OF_PENDING_DELETION_KEY` audit flag/metric for crypto calls on a pending key (currently `DisabledKeyException`), e-mail to tenant admins, configurable bounds. The `KmsController#deleteKey` bypass of the waiting period is still open (needs your decision).
- Acceptance criteria:
  - Given no window in the request, when deletion is scheduled, then `deletionDate = now + 30 days`.
  - Given a key pending deletion, when `encrypt` is called, then HTTP 409 `KeyUnavailable` and one audit row with the dedicated flag.
- Estimated complexity: S

**US-KMS-042 — AWS-aligned rotation semantics**

- Priority: MEDIUM
- Category: Feature
- Current situation: rotation accepted for every key spec, any period ≥ 1 day, enabling rotation rotates immediately (CR-024); `listKeyRotations` lists all versions including the first.
- User story: As a key owner, I want rotation to behave like AWS KMS (symmetric keys, predictable schedule, same key id, old material kept), so that the rotation guarantees match what I expect from a KMS.
- Functional requirements:
  - Automatic rotation allowed for `SYMMETRIC_DEFAULT` keys with origin `WAMS_KMS` by default; asymmetric and HMAC keys are rejected with a clear error unless `app.kms.rotation.allow-asymmetric=true` (WAMS extension, off by default; if enabled, document that verifiers must keep old public keys).
  - Period range 90–2560 days†, default 365 (bounds configurable); first rotation is scheduled one period after enabling (or after the last rotation), never immediately.
  - On-demand rotation (`rotateKey`) limited per key (configurable, default 10†); response returns the new version id and date.
  - `listKeyRotations` returns only rotation events (versions created by rotation or import), with type `AUTOMATIC|ON_DEMAND|IMPORT`.
  - Old versions stay enabled for decrypt; nothing removes them automatically.
  - **Decision D-03 (no silent break)**: keys that already have rotation enabled on an asymmetric/HMAC spec or a period < 90 days are grandfathered — they keep rotating and a warning is logged/audited — but new enabling and period changes follow the new rules. Rejection of asymmetric rotation and the 90-day minimum are on by default for new settings (`app.kms.rotation.allow-asymmetric=false`, `app.kms.rotation.min-period-days=90`).
- Technical implementation suggestions:
  - `KmsKey#validateBeforeSave` (rotation rules), `KeyManagementService#updateKeyRotation/rotateKey/listKeyRotations`, `KmsKeyVersion` (add `rotationType`, `rotatedBy` columns via Flyway), `KeyRotationService`.
  - Dependencies: US-KMS-011, US-KMS-014, US-KMS-015.
- Acceptance criteria:
  - Given an RSA signing key, when automatic rotation is enabled, then HTTP 400 `UnsupportedOperation`.
  - Given rotation enabled with a 90-day period on 2026-01-01, when the job runs on 2026-02-01, then no rotation; on 2026-04-01 one rotation.
  - Given the on-demand limit reached, when `rotateKey` is called, then HTTP 429/409 `LimitExceeded`.
- Estimated complexity: M
- Status: IMPLEMENTED — confirmed. Symmetric-only rule on create/enable (`app.kms.rotation.allow-asymmetric`), period bounds `min/max-period-days` (90/2560) checked when rotation is enabled or its period changes (the entity no longer rejects other periods, so grandfathered keys keep rotating), first rotation one period after `rotationEnabledDate` (new column), on-demand quota (`on-demand-limit`, 10, `KeyLimitExceededException`), `KmsKeyVersion.rotationType` (enum `IEnumRotationType.Types`: AUTOMATIC, ON_DEMAND, IMPORT), `rotateKeyAutomatic` used by the job, `listKeyRotations` excludes the initial version and returns `type` (`list-only-rotation-events`). Not done: grandfather warning/audit, HTTP status mapping of the new exception, explicit `UnsupportedOperation` code (uses `KeyRotationException`). **Update (P2):** the rotation job logs a warning when it rotates a grandfathered key (asymmetric spec or period below the minimum).

**US-KMS-043 — Decrypt without key id for symmetric ciphertexts**

- Priority: MEDIUM
- Category: Feature
- Current situation: `DecryptRequest.keyId` is mandatory (`MissingKeyIdException`); ciphertext carries only a version id.
- User story: As a service that stores ciphertexts, I want to decrypt without remembering which key produced them, so that I only keep the blob (as with AWS symmetric keys).
- Functional requirements:
  - Envelope v2 (US-KMS-020) embeds the key id; when `keyId` is absent for a symmetric key, it is taken from the envelope.
  - If both are supplied and differ → `IncorrectKey` error (US-KMS-044); asymmetric keys still require `keyId`.
  - Encrypt/Decrypt responses return `encryptionAlgorithm`.
  - The tenant check stays: the embedded key id is looked up only in the caller's tenant; authorization (US-KMS-006) applies to the resolved key.
- Technical implementation suggestions:
  - `CiphertextEnvelope` (parse key id), `EncryptionService#decrypt`, `EncryptRequest/DecryptRequest/…Response` (additive fields).
  - Dependencies: US-KMS-020, US-KMS-006.
- Status: IMPLEMENTED — confirmed (partial). `EncryptionService#decrypt`: when `keyId` is absent, the key id is read from a v2 envelope (looked up in the caller's tenant only); a legacy blob or an invalid blob still gives `MissingKeyIdException`; when both are given and differ, the existing v2 check raises `InvalidCipherTextException` (not a dedicated `IncorrectKey`: US-KMS-044 not done). Works for any key type (the key id is in the envelope). **Not done:** `encryptionAlgorithm` in Encrypt/Decrypt responses, authorization on the resolved key (US-KMS-006), the HTTP 404 mapping. Envelope v2 is only produced when `app.kms.crypto.envelope-v2=true`. `KmsController#decrypt` now resolves the key id only when one is supplied (a blank `keyId` is passed as null to the service); the `DecryptRequest.keyId` DTO constraint was already optional.
- Acceptance criteria:
  - Given a v2 ciphertext from key K, when decrypt is called without `keyId`, then plaintext is returned and the response carries K.
  - Given a ciphertext from key K and `keyId = L`, when decrypting, then HTTP 400 `IncorrectKey`.
  - Given a ciphertext whose embedded key belongs to another tenant, when decrypting, then HTTP 404.
- Estimated complexity: S

**US-KMS-044 — Error taxonomy, request limits and tag semantics**

- Priority: MEDIUM
- Category: Feature
- Current situation: ~100 exception classes, many wrapped into generic ones (`EncryptionException`, `DecryptionException`); limits missing (CR-008, CR-033); wrong exception for duplicate alias (CR-028).
- User story: As an API consumer, I want a documented, stable set of error codes and the same size limits as AWS KMS, so that client code can react to errors precisely.
- Functional requirements:
  - Stable error body `{code, message, requestId}` with codes: `NotFound`, `Disabled`, `KeyUnavailable` (pending deletion/import), `InvalidKeyUsage`, `InvalidCiphertext`, `IncorrectKey`, `InvalidGrantId`, `InvalidState`, `AlreadyExists`, `LimitExceeded`, `Throttling`, `AccessDenied`, `ValidationError`; HTTP 400/403/404/409/429 consistently mapped.
  - Limits (configurable, defaults AWS-like†): Encrypt/Sign/MAC input 4096 bytes (larger data must use data keys), `numberOfBytes` 1–1024, description 8192, tags ≤ 50 per key (key ≤128, value ≤256), alias ≤256.
  - `TagResource` is an upsert on tag key; duplicates in one request rejected with 400.
  - Typed crypto errors are no longer re-wrapped (`CryptBadTagException` → `InvalidCiphertext`, wrong key → `IncorrectKey`).
- Technical implementation suggestions:
  - Mapping table in `KmsExceptionHandler`; code attribute on `KmsException` base class; remove broad `catch (Exception)` wrappers in `EncryptionService`; limits in `AppProperties` and DTO constraints (extends US-KMS-009; **decision D-01**: 4096 bytes default for encrypt/sign/MAC input, configurable).
  - Dependencies: US-KMS-009, US-KMS-031.
- Acceptance criteria:
  - Given a 5 000-byte plaintext, when encrypt is called with default limits, then HTTP 400 `ValidationError`.
  - Given a tampered ciphertext, when decrypt is called, then code `InvalidCiphertext` and HTTP 400.
  - Given the same tag key submitted twice, when `tagResource` is called, then the value is updated, no 500.
- Estimated complexity: M
- Status: IMPLEMENTED — confirmed (partial). `tagResource` is an upsert, rejects duplicate tag keys in one request (`KeyValidationException`), tag key ≤128 / value ≤256, ≤50 tags per key (`app.kms.limits.max-tags-per-key`, `KeyLimitExceededException`), also checked at key creation. Input size limits (4096 bytes, numberOfBytes) were already in place (US-009, `KmsLimits`). Not done: stable error body `{code,message,requestId}` and code mapping (the response body is produced by the shared `ControllerExceptionHandler` library), description 8192 (column size), removal of generic re-wrapping in crypto services. **Update (P2):** opt-in stable error body `{code, message, requestId}` (`app.kms.error-body.enabled`, default false; codes from `KmsErrorCodes`, quota errors answer 409); typed errors are no longer re-wrapped in `EncryptionService` (managed errors kept, a bad authentication tag/padding becomes `InvalidCipherTextException`; "no version could decrypt" stays `DecryptionException`). Not done: description 8192 (column size), other services' generic catches. **Update (developer diagnostics):** `KmsErrorCatalog` (code, indicative HTTP status, meaning, how to fix) served by `GET /api/v1/private/kms/errors`; the opt-in error body now also has `exception`, `hint`, `timestamp`, `path` (and, with `app.kms.error-body.include-details=true`, development only, the root cause and 8 stack frames); `KmsController` logs an expected business error on one WARN line (`code`, `exception`, `message`, `tenant`, `keyId`, `action`, `requestId`, stack trace only at DEBUG) and an unexpected one at ERROR with the stack trace; tenant, key and operation are put in the MDC by `KmsAuditAspect` and shown on every log line by `logging.pattern.level` in `key-service.yml`; `KmsStartupDiagnostics` logs the effective settings at startup and one WARN line per permissive/legacy setting ("what - why - Fix: property=value"); messages of "key not enabled" (8 places) now give the key id, its status and what to do (`KmsMessages`), and "KMS Key not found" in `DataKeyService` gives the key id and tenant.

**US-KMS-046 — Policy conditions and grant constraints**

- Priority: MEDIUM
- Category: Feature
- Current situation: `CreateGrantRequest.GrantConstraints` and policy `Condition` blocks are stored but never evaluated (CR-004).
- User story: As a key owner, I want to restrict key use to specific encryption contexts, so that a service can only decrypt data that was encrypted for its own purpose (confused-deputy protection).
- Functional requirements:
  - Evaluator (from US-KMS-006) supports a minimal set of condition keys: `kms:EncryptionContext:<key>`, `kms:EncryptionContextKeys`, `kms:CallerTenant`, `kms:KeyUsage`; operators `StringEquals`, `StringLike`, `ForAllValues:StringEquals`.
  - Grant constraints `EncryptionContextEquals` / `EncryptionContextSubset` enforced on Encrypt/Decrypt/ReEncrypt/GenerateDataKey*.
  - Unsupported condition keys in a policy are rejected at `PutKeyPolicy` (no silently ignored conditions).
- Technical implementation suggestions:
  - `KeyAuthorizationService` condition evaluation, `KeyPolicyValidator` (validate supported keys), `KeyPolicyService#createGrant` (validate constraints).
  - Dependencies: US-KMS-006.
- Acceptance criteria:
  - Given a grant with `EncryptionContextSubset {app:"ims"}`, when decrypt is called with context `{app:"mms"}`, then HTTP 403.
  - Given a policy with an unsupported condition key, when put, then HTTP 400.
- Estimated complexity: M
- Status: IMPLEMENTED — confirmed (partial). `KeyAuthorizationService` evaluates statement `Condition`s (operators `StringEquals`, `StringLike`, `ForAllValues:StringEquals`; keys `kms:EncryptionContext:<name>`, `kms:EncryptionContextKeys`, `kms:CallerTenant`) and grant constraints `encryptionContextSubset`/`encryptionContextEquals`, using the encryption context read from the request body by `KmsAuthorizationAspect` (new default method `IKeyAuthorizationService#evaluate(..., encryptionContext)`). Deviation (decision D-14): a statement with an unsupported operator/key is ignored with a warning instead of being rejected at PutKeyPolicy, because `KeyPolicyValidator` already accepts a wider operator set and rejecting would invalidate existing policies. Not done: `kms:KeyUsage`, `kms:CallerAccount`/`ViaService`. **Update (P3):** `kms:KeyUsage` and `kms:CallerAccount` (same value as `kms:CallerTenant`) are now supported.

**US-KMS-047 — DescribeKey, GetPublicKey and ListKeys response parity**

- Priority: LOW
- Category: Feature
- Current situation: `describeKey` lacks `encryptionAlgorithms`, `signingAlgorithms`, `macAlgorithms`, `keyManager`, `validTo`; `listKeys` returns full details and a tenant-wide grant count (CR-033, CR-051).
- User story: As a client developer, I want key metadata to tell me which algorithms I can use and who manages the key, so that I do not need out-of-band knowledge.
- Functional requirements:
  - `DescribeKey` adds `encryptionAlgorithms`, `signingAlgorithms`, `macAlgorithms` (from `AlgorithmMapper`), `keyManager` (`WAMS` | `CUSTOMER` | `SERVICE` for US-KMS-049), `validTo`, `expirationModel`.
  - `GetPublicKey` adds the same algorithm lists.
  - `ListKeys` entries reduced to `keyId` + `keyWrn` by default; details via `DescribeKey` (full detail behind `?details=true` for compatibility).
- Technical implementation suggestions:
  - `KmsDtos.DescribeKeyResponse.KeyMetadata`, `GetPublicKeyResponse`, `ListKeysResponse`; mappers `KmsKeyMapper`.
  - Dependencies: US-KMS-013, US-KMS-027.
- Acceptance criteria:
  - Given an RSA_2048 `SIGN_VERIFY` key, when described, then `signingAlgorithms` lists the RSASSA PKCS1/PSS variants and `encryptionAlgorithms` is empty.
  - Given `listKeys` without parameters, then entries contain only id and WRN.
- Estimated complexity: S
- Status: IMPLEMENTED — confirmed (partial). `describeKey` now fills `encryptionAlgorithmSpecs`, `signingAlgorithms`, new `macAlgorithms` (per key usage), `keyManager` (WAMS/CUSTOMER) and `validTo` (`macAlgorithms` also added to the create-key metadata DTO). `getPublicKey` already returned the algorithm lists (US-013). Not done: reduced `listKeys` by default / `details=true` — it would remove fields the UI and other consumers read; `keyWrn` is already present in the entries. `SERVICE` key manager waits for US-049. **Update (P3):** opt-in reduced listing `app.kms.list-keys.reduced=true` (entries with only `keyId` and `keyWrn`); the default keeps the full entries. Query projections are not used: `KeyManagementServiceTest` pins `findByTenant`.

**US-KMS-048 — Sign/Verify with message digest** *(DEFERRED — decision D-08: no WAMS consumer identified; implement when one appears)*

- Priority: LOW
- Category: Feature
- Current situation: only RAW messages (Base64 in JSON), no size handling.
- User story: As a service signing large documents, I want to send a pre-computed digest, so that I do not upload the whole content (AWS `MessageType=DIGEST`).
- Functional requirements:
  - Optional `messageType` = `RAW` (default) | `DIGEST` on `SignRequest`/`VerifyRequest`; DIGEST length must match the algorithm hash (32/48/64 bytes) and uses `NONEwithRSA`/`NONEwithECDSA` + DigestInfo handling as appropriate.
  - RAW limited to the message size limit of US-KMS-044.
- Technical implementation suggestions:
  - `IEnumSignatureAlgorithm` (digest metadata), `CryptoService#signData/verifySignature`, `SigningService`.
  - Dependencies: US-KMS-011, US-KMS-044. Implement only if a WAMS consumer signs large content (to confirm — JWT signing in `TokenService` uses its own flow).
- Acceptance criteria:
  - Given a SHA-256 digest and `RSASSA_PKCS1_V1_5_SHA_256`, when signed as DIGEST, then the signature verifies against the RAW message with the same algorithm.
  - Given a digest of wrong length, when signed, then HTTP 400.
- Estimated complexity: M

**US-KMS-049 — Service-managed keys for WAMS services**

- Priority: MEDIUM
- Category: Feature
- Current situation: each WAMS service that needs encryption must create and manage its own key; no platform-owned keys exist.
- User story: As a WAMS service owner (IMS, MMS, token service…), I want a default tenant key managed by the platform (`alias/wams/<service>`), so that I get encryption at rest without key administration.
- Functional requirements:
  - On first use by an authenticated service principal, KMS creates (idempotently) a symmetric key with alias `alias/wams/<service>` in the tenant, `keyManager=SERVICE`.
  - These keys: cannot be deleted/disabled/have their policy edited by tenant users; rotated automatically (US-KMS-042); usable only by the owning service principal; visible in listings and fully audited.
  - Reserved alias prefix enforced (US-KMS-040).
- Technical implementation suggestions:
  - `KeyManagementService#getOrCreateServiceKey(tenant, service)`; marker column or tag `wams:managed=true` (Flyway); `KeyAuthorizationService` rule "service-managed keys: only owner principal"; endpoint `POST /api/v1/private/kms/service-keys/{service}` guarded by service-to-service identity.
  - Dependencies: US-KMS-006, US-KMS-040, US-KMS-042; principal naming agreed with IMS. Relevance to be confirmed with the owners of the consuming services.
- Acceptance criteria:
  - Given service `ims` calls for its key twice, when executed, then one key and one alias exist.
  - Given a tenant admin tries to schedule deletion of `alias/wams/ims`, when called, then HTTP 403.
- Estimated complexity: M
- Status: IMPLEMENTED — confirmed (partial). Opt-in: `app.kms.service-keys.enabled` (default false) enables `POST /api/v1/private/kms/service-keys/{service}` (caller `svc:<service>` or tenant admin) calling `KeyManagementService#getOrCreateServiceKey` (idempotent, symmetric, rotation 365 days, alias `alias/wams/<service>`). Service-managed keys cannot be disabled, scheduled for deletion or deleted by tenant users (`OperationNotAllowedException`). **Update (P1):** `KeyAuthorizationService` restricts the crypto operations of a service-managed key to `svc:<service>` (applies when authz mode is not off) and `describeKey` returns `keyManager=SERVICE`. Not done: marker column (the reserved alias is the marker), principal naming agreement with IMS.

**US-KMS-050 — Per-tenant quotas and throttling**

- Priority: MEDIUM
- Category: Security
- Current situation: no limit on keys, grants, aliases, or request rate per tenant; a noisy tenant can monopolize crypto CPU and the DB.
- User story: As a platform operator, I want per-tenant resource and rate quotas, so that one tenant cannot degrade the service for the others.
- Functional requirements:
  - Resource quotas (configurable per tenant, defaults): max keys, aliases per tenant, grants per key, tags per key.
  - Request-rate limits per tenant and per operation class (cryptographic, management), token-bucket; exceeding → HTTP 429 `Throttling` with `Retry-After`.
  - Quota usage visible via an admin endpoint; limits overridable per tenant (stored configuration).
- Technical implementation suggestions:
  - `QuotaService` (counts via cheap `count` queries or counters), `HandlerInterceptor` rate limiter using Caffeine buckets (no new dependency; single-node accuracy documented, cluster-wide only if shared store is added later), `AppProperties` `app.kms.quota.*`.
  - Dependencies: US-KMS-044 (error codes), US-KMS-034 (config).
- Acceptance criteria:
  - Given a tenant limit of 10 req/s, when 20 requests arrive within a second, then at least 10 receive 429 with `Retry-After`.
  - Given the key quota reached, when `createKey` is called, then HTTP 409/429 `LimitExceeded`.
- Estimated complexity: M
- Status: IMPLEMENTED — confirmed (partial). All off by default (0): `app.kms.quota.max-keys`, `max-aliases`, `max-grants-per-key` (`KeyLimitExceededException`); `TenantRateLimitInterceptor` on `/api/**` with `requests-per-second` and `crypto-requests-per-second` per tenant (fixed 1-second window, Caffeine, node-local, HTTP 429 + `Retry-After: 1`). Not done: per-tenant overrides, quota usage endpoint, `Throttling` error body. **Update (P2):** per-tenant overrides `app.kms.quota.tenants.<tenant>.<max-keys|max-aliases|max-grants-per-key|requests-per-second|crypto-requests-per-second>` (`TenantQuotaService`), usage endpoint `GET /api/v1/private/kms/quota` (tenant admin), HTTP 429 body `{code:"Throttling",...}`. Not done: usage of grants per key in the endpoint, persisted (database) overrides.

**US-KMS-051 — CloudTrail-grade audit events**

- Priority: LOW
- Category: Feature
- Current situation: audit rows carry action, key id, principal, ip, status, execution time; no request id, no encryption context, no version, no system events (CR-009).
- User story: As a compliance officer, I want audit events rich enough to reconstruct who used which key version for what purpose, so that investigations don't need application logs.
- Functional requirements:
  - Additional fields: `requestId` (also returned as response header and in error bodies), `keyVersionId`, `encryptionContext` (keys and values; documented as non-secret), `callerType` (`USER|SERVICE|SYSTEM`), `errorCode`.
  - System events: automatic rotation, scheduled/permanent deletion, import expiry, authorization denials.
  - Query by action, principal, time range; export endpoint (paginated JSON).
- Technical implementation suggestions:
  - `KmsAuditLog` (Flyway columns), audit aspect from US-KMS-010, servlet filter creating `requestId` (MDC for logs).
  - Dependencies: US-KMS-010, US-KMS-044.
- Acceptance criteria:
  - Given an encrypt with context `{app:"ims"}`, when audited, then the row contains key version and the context.
  - Given the rotation job rotates a key, when audited, then a `SYSTEM` event with the new version id exists.
- Estimated complexity: M
- Status: IMPLEMENTED — confirmed (partial). New `RequestIdFilter` (X-Request-Id accepted/generated, MDC `requestId`, response header); `KmsAuditLog` columns `requestId`, `callerType` (USER/SYSTEM), `keyVersionId` exposed in `AuditLogResponse.LogEntry`; `IAuditService#logSystemEvent` used by the rotation job to record the new version id. Not done: encryption context in audit rows, `SERVICE` caller type, other system events (deletion, import expiry), requestId in error bodies, query by action/principal and export endpoint. **Update (P2):** encryption context of the call stored in the audit row (`requestDetails`, exposed as `encryptionContext`), caller type SERVICE for `svc:` principals, search/export `GET /api/v1/private/kms/audit?keyId&action&principal&from&to&page&size` (tenant admin, max 1000 per page). System events: the deletion job (`DELETE_KEY`) and the expiry warning job (`KEY_EXPIRY_WARNING`) were already audited as SYSTEM; there is no separate import-expiry job.

**US-KMS-052 — BYOK wrapping parity** *(DEFERRED — decision D-08: schedule after all other stories, only when a tenant needs to import asymmetric/HMAC keys)*

- Priority: LOW
- Category: Feature
- Current situation: wrapping key fixed to RSA 2048 with direct OAEP; `decryptWithPrivateKey` OAEP-SHA-256 only, so only short symmetric material can be imported (CR-021).
- User story: As a tenant admin with an existing HSM or key ceremony, I want to import asymmetric or HMAC keys using a hybrid wrapping scheme, so that I can bring any supported key type.
- Functional requirements:
  - `GetParametersForImport` accepts `wrappingKeySpec` (RSA_2048/3072/4096) and `wrappingAlgorithm` (`RSAES_OAEP_SHA_256`, `RSA_AES_KEY_WRAP_SHA_256`); PKCS#1 v1.5 not offered.
  - Import validates material against the target `keySpec` (derives and stores the public key for asymmetric keys).
  - Re-import of the same material allowed for keys with expired material (same key bytes check by hash).
- Technical implementation suggestions:
  - `CryptoService#generateWrappingKey/decryptWithPrivateKey` (RSA-AES key wrap = RSA-OAEP of an AES key + AES key wrap (`AESWrap`/`AES/KWP`) of the material — **decision D-07: JDK only, no new dependency** — the project runs on Java 17, which provides `AES/KWP/NoPadding`; if a needed primitive is missing the story stays deferred), `KeyManagementService#importKeyMaterial`.
  - Dependencies: US-KMS-012, US-KMS-007.
- Acceptance criteria:
  - Given an RSA_3072 PKCS#8 private key wrapped with `RSA_AES_KEY_WRAP_SHA_256`, when imported, then sign/verify work and `getPublicKey` returns the derived public key.
  - Given a wrong wrapping algorithm, when imported, then HTTP 400.
- Estimated complexity: L

**US-KMS-053 — Data-key request parity (`keySpec` / `numberOfBytes`)**

- Priority: LOW
- Category: Feature
- Current situation: `GenerateDataKeyRequest.keySize` in bits (128/192/256).
- User story: As a client migrating code written for AWS KMS, I want to request data keys by `keySpec` (`AES_128`/`AES_256`) or `numberOfBytes`, so that existing call patterns work.
- Functional requirements:
  - Accept `keySpec` and `numberOfBytes` (1–1024) in addition to `keySize`; exactly one must be given; `keySize` remains supported.
  - Non-AES sizes (`numberOfBytes` ≠ 16/24/32) return a raw random key of that length (as AWS does), not an AES key.
- Technical implementation suggestions:
  - `KmsDtos.GenerateDataKeyRequest` (+ `…WithoutPlaintextRequest`), `DataKeyService#generateDataKey/generateAesKey`.
  - Dependencies: US-KMS-011, US-KMS-009.
- Status: IMPLEMENTED — confirmed. `GenerateDataKeyRequest` gains `keySpec` and `numberOfBytes` (validated 1–1024); `DataKeyService#generateDataKey` accepts at most one of `keySize`, `keySpec`, `numberOfBytes` (more than one → `WrongKeySizeException`); no selector keeps AES-256; 16/24/32 bytes give an AES key, any other length a raw `SecureRandom` key; `GenerateDataKeyWithoutPlaintextRequest` already had `keySpec` and now forwards it (its `numberOfBytes` was not added).
- Acceptance criteria:
  - Given `keySpec=AES_256`, when called, then a 32-byte key is returned and wrapped.
  - Given both `keySize` and `numberOfBytes`, when called, then HTTP 400.
- Estimated complexity: S

---

## 3. Deliberately not aligned (documented)

| AWS capability | Decision | Reason |
|---|---|---|
| Multi-Region keys (`mrk-*`, ReplicateKey, UpdatePrimaryRegion) | Not aligned | WAMS runs one deployment; current replicas unusable (CR-032); hide per US-KMS-033 |
| Custom key store with CloudHSM / external key store (XKS) | Not aligned; only the provider SPI (US-KMS-030) | No HSM/XKS consumer; simulation misleading |
| KEY_AGREEMENT / DeriveSharedSecret | Not aligned | No WAMS consumer; adds attack surface |
| Cross-account key use | Not aligned | Would weaken tenant isolation; revisit only for the super-tenant/service case via US-KMS-049 |
| Grant tokens / eventual-consistency model | Not aligned | WAMS targets strong consistency (US-KMS-005) |
| Nitro Enclave `Recipient` attestation | Not aligned | Not applicable |
| Per-version enable/disable | Kept as WAMS extension | Useful incident-response tool; guarded by US-KMS-015 |
| `Verify` returning 200 with `valid=false` | Kept as WAMS extension | Simpler for callers; document the difference |

## 4. Suggested placement in the implementation sequence

| After | Insert |
|---|---|
| US-KMS-009 and US-KMS-031 | US-KMS-044 (error/limits), US-KMS-040 |
| US-KMS-015 and US-KMS-010 | US-KMS-041 |
| US-KMS-014 | US-KMS-042 |
| US-KMS-020 | US-KMS-043 |
| US-KMS-006 | US-KMS-046, then US-KMS-049 |
| US-KMS-027 and US-KMS-013 | US-KMS-047 |
| Phase 4 | US-KMS-050, US-KMS-051 |
| Optional, on demand | US-KMS-048, US-KMS-052, US-KMS-053 |

Breaking-change notes: US-KMS-041 (default window 7 → 30 days) and US-KMS-042 (asymmetric/HMAC rotation refused, minimum period 90 days) change existing behaviour — roll out with release notes and the configuration flags named in each story. US-KMS-040 renames stored aliases (migration needed).
