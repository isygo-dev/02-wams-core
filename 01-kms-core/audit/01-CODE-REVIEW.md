# 01 — KMS Core Code Review

Module: `D:\work\isygo\02-wams-core\01-kms-core` (modules `01-kms-jpa`, `02-kms-shared`, `03-kms-starter-parent`; `04-kms-starter-ui` not reviewed: front-end).
Method: static reading of the Java code, no execution, no test analysis. No secret value is reproduced in this document.

## 0. Scope and limits of the review

- The JWT filter (`JwtKmsAuthFilter`), `RequestContextService`, `CrudTenantService`, `ControllerUtils` and the `service-stack-*` libraries come from external artifacts that are not part of the module. Findings that depend on them are tagged **[VERIFY]**.
- Runtime configuration was reviewed in `D:\work\isygo\00-root\01-docker\config-files\key-service.yml` (secret values not reproduced). Facts used below: PostgreSQL datasource with default pool settings; `spring.jpa.hibernate.ddl-auto: update` and Flyway `enabled: false`; Quartz JDBC store **without** `isClustered`/`instanceId`; `spring.cache.jcache.provider` = Hazelcast while the code defines a Caffeine `CacheManager` bean; log level INFO to file `kms.log`; JWT secret and Feign internal key stored as static values in the YAML; no CORS, payload-limit, authorization, master-key or audit-retention settings.
- File/line references are indicative (state of `main` at review time); method names are the stable reference.

## 1. Summary

| Priority | Count | Themes |
|---|---|---|
| CRITICAL | 6 | private wrapping key returned by API, key material in clear in DB, crypto failures swallowed (silent data loss), no runtime authorization, secrets in logs, client-controlled privileges on token endpoint |
| HIGH | 9 | stale caches, version-unaware sign/MAC/data-key, broken BYOK, stub `getPublicKey`, broken `generateDataKeyPair` (EC), audit gaps, rotation config bugs, unbounded inputs, CORS/security config |
| MEDIUM | 20 | lifecycle guards, expiry not enforced, alias consistency, pagination, AAD encoding, RSA spec handling, transactions and hot-path performance, controller duplication |
| LOW | 8 | dead code, constant-time compare, DTO/API file size, exception-handler side effects |

What is **good and must be preserved**: tenant is always taken from the authenticated context (`requestContextService().getCurrentContext().getSenderTenant()`), never from the request; every key lookup is `findByTenantAndKeyId`; AES-GCM with random 96-bit IV and 128-bit tag; RSA-OAEP-SHA-256 as default; MAC verification uses `MessageDigest.isEqual`; usage/spec compatibility is validated in `KmsKey.validateBeforeSave`.

---

## 2. Findings

Format: **ID — Priority — Category** · Class#method · Current behavior · Problem · Proposed improvement · Benefit.

### 2.1 Security

**CR-001 — LOW (reclassified; originally CRITICAL — CORRECTED) — Security (defense in depth)**
- **Correction (found while implementing US-KMS-001):** the REST endpoint does **not** return `ImportParametersResponse`. `KmsController#getParametersForImport` maps it to `GetParametersForImportResponse` containing only the Base64 public key. The private wrapping key was never exposed by the API; the internal service DTO merely carried it. Residual risk: the internal DTO/record could be serialized by mistake in future code. Mitigated by `@JsonIgnore` + redacted `toString` on `KeyPairMaterial.privateKey` (done).
- Original (inaccurate) text follows.
- Class/method: `KeyManagementService#getParametersForImport` (≈L970-1005); `KeyPairMaterial` record; `KmsDtos.ImportParametersResponse.wrappingKey`.
- Current: the response field `wrappingKey` is a `KeyPairMaterial(privateKey, publicKey)`; the code comment says "includes public key only" but the record also carries the **private** wrapping key, which is serialized by Jackson.
- Problem: the private key that protects imported key material is sent to the caller (and any proxy/log in between), defeating the BYOK wrapping.
- Improvement: return only the public key (+ spec, token, expiry) in a dedicated DTO; never serialize `privateKey`.
- Benefit: BYOK confidentiality restored.

**CR-002 — CRITICAL — Security**
- Class: `KmsKey.keyMaterial`, `KmsKeyVersion.keyMaterial`, `KmsKey.privateWrappingKey`, `KmsKey.importToken` (`@Lob byte[]`, no `@Convert`/encryption); `CryptoService#generateKeyMaterial`; `KeyManagementService#createKey`.
- Current: raw AES/HMAC keys and PKCS#8 private keys are persisted in clear, twice (key row and version row), and read by crypto services directly.
- Problem: a DB dump, backup, replica or SQL read access exposes every tenant's keys; the KMS gives no protection beyond the DB. There is no root/master key (KEK) protecting stored material.
- Improvement: envelope-encrypt material at rest with a master key held outside the DB (env/secret store now, HSM provider later), stored with key id + IV; decrypt on demand; remove the duplicate copy on `KmsKey`.
- Benefit: DB compromise no longer equals key compromise; prerequisite for HSM integration.

**CR-003 — CRITICAL — Bug / Data loss**
- Class/method: `CryptoService#encryptData` (L229-243), `#generateDataKey` (L471-481), `#decryptKeyMaterial` (L504-521); `EncryptionService#encrypt`, `DataKeyService#generateDataKey`.
- Current: `encryptData` catches every exception, logs, and **returns `new byte[0]`**; `EncryptionService` then wraps the empty array in the version envelope and returns HTTP success. `generateDataKey` returns `Map.of()` on failure; `decryptKeyMaterial` returns an empty array.
- Problem: a caller can store a "ciphertext" that holds nothing and later cannot decrypt it. Also, `plaintext.length == 0` returns an empty array instead of a valid ciphertext of the empty message (non-round-trippable).
- Improvement: throw typed exceptions (`EncryptionException`, `InvalidKeyLengthException`…); encrypt empty plaintext properly (or reject explicitly); remove `Map.of()` / empty-array fallbacks.
- Benefit: no silent data loss.

**CR-004 — CRITICAL — Security**
- Class: all of `KmsController`, `EncryptionService`, `SigningService`, `DataKeyService`, `KeyManagementService`, `KeyPolicyService`; `KeyPolicyValidator`; `SecurityConfig`.
- Current: key policies (`KmsKeyPolicy`) and grants (`KmsKeyGrant`) can be created/read/revoked, but **nothing evaluates them**. `KeyPolicyValidator` is only called for the lock-out check at creation/put. `ApiPermissionRepository` is injected in `SecurityConfig` but the role-based block is commented out. No `@PreAuthorize` anywhere.
- Problem: any authenticated principal of a tenant can encrypt, decrypt, sign, disable, schedule deletion, change policy or read audit logs of **any** key of that tenant. Policies/grants give a false sense of protection.
- Improvement: a single `IKeyAuthorizationService.check(tenant, principal, keyId, action)` evaluated in the service layer (policy statements + active, non-expired grants + tenant-admin role), default-deny when a policy exists, with a configurable compatibility mode for keys without policy.
- Benefit: real key ownership/least-privilege, aligned with the policy/grant model already exposed in the API.

**CR-005 — CRITICAL — Security**
- Class/method: `PasswordController` (L58, L80: `log.info("password generated for {}/{} : {}", …, accessKeyResponse.getKey())`), `PublicPasswordController` (≈L236, same message); `log.info(...)` of `@Data` request DTOs (`PasswordController` L69, L118, L131, L146, `PublicPasswordController` L172, L187, L203, L225) where `MatchesRequestDto`, `AccessRequestDto`, `CheckPwdRequestDto` contain `password`; `KmsKey`/`KmsKeyVersion` are `@Data` (generated `toString` includes `keyMaterial`, `privateWrappingKey`, `importToken`).
- Problem: generated passwords/OTP and user passwords are written to logs at INFO; any accidental `log.debug("{}", key)` would print key bytes.
- Improvement: remove the value from the log message; add `@ToString.Exclude` on every secret field and on DTO `password`; log ids only.
- Benefit: no credential or key leakage through logs/Kibana.

**CR-006 — CRITICAL — Security [VERIFY trust model]**
- Class/method: `PublicPasswordController#getAccess` + `AccessRequestDto` (`isAdmin`, `authorities` supplied by the client) → `tokenService.buildAccessToken(..., accessRequest.getIsAdmin())`, `buildAuthorityToken(..., accessRequest.getAuthorities())`.
- Current: the endpoint (`/api/v1/public/password/access`) validates only the credential and then mints access/refresh/authority tokens using the `isAdmin` flag and authority list **sent by the caller**.
- Problem: any user with valid credentials can request `isAdmin=true` and arbitrary authorities. Acceptable only if the endpoint is reachable exclusively by a trusted service (IMS) through service-to-service authentication, which is not enforced in this module.
- Improvement: derive admin flag/authorities server-side from IMS (or require a service-to-service credential and reject the fields otherwise).
- Benefit: closes a privilege-escalation path.

**CR-007 — MEDIUM (reclassified after reading the filter source) — Security**
- **Update (US-KMS-008):** the JWT filter (`AbstractJwtAuthFilter`, in `01-wams-stack/05-service-stack-web`) itself returns 401/redirect when no token is present and does not continue the chain, and skips only `/**/public/**` and requests with a valid `X-Auth-Signature`/`X-Auth-Message` HMAC. So `permitAll("**")` is a missing second layer, not an open door. The real exposure is CR-075.
- Original text follows.

**CR-007 (original)**
- Class: `SecurityConfig#securityFilterChain` (L47-60).
- Current: `.requestMatchers("**").permitAll()` is declared **before** `.anyRequest().authenticated()`; the matcher semantics for a bare `"**"` depend on the matcher implementation. Large commented-out block; `ApiPermissionRepository` injected but unused. CORS: `allowedOrigins("*")`, methods `*`, headers `*` on a KMS (L112).
- Problem: intent unclear, risk that all routes (including `/api/v1/private/**`) are `permitAll`, in which case `requestContextService().getCurrentContext()` may be null or stale. Wildcard CORS is inappropriate for a cryptographic service.
- Improvement: explicit allow-list (`/api/v1/public/**`, swagger if enabled by profile) then `anyRequest().authenticated()`; CORS origins from configuration; delete dead blocks and unused injection.
- Benefit: deterministic perimeter.

**CR-008 — HIGH — Security**
- Class: `KmsController#generateRandom` / `DataKeyService#generateRandom` (L180-186); `KmsDtos.GenerateRandomRequest.numberOfBytes`.
- Current: the description says "1-1024" but no `@Min/@Max`/`@NotNull`; `new byte[n]` with n from the caller.
- Problem: negative → `NegativeArraySizeException` (500); very large → memory exhaustion (DoS). Same for plaintext/ciphertext size on `EncryptRequest`, `DecryptRequest`, `SignRequest` (no `@NotBlank` on `keyId`/`plaintext`, no max size → NPE → generic `EncryptionException`).
- Improvement: Bean Validation on all crypto DTOs, configurable max payload size, `@Valid` on controller parameters.
- Benefit: predictable 400s, protection against resource exhaustion.

**CR-009 — HIGH — Security / Audit**
- Class: `AuditServiceImpl#logAction`; `KmsController` (≈60 call sites); `KmsAuditLog`.
- Current: audit is written from the controller **after** success only, status hard-coded `"SUCCESS"`, `errorMessage` never populated; failed/denied operations (bad tag, disabled key, wrong tenant key) leave no trace. `generateRandom` logs the action twice (L1510-1520). Read-only calls (`describe`, `list`) write one row each. Insert is synchronous on the encrypt/decrypt hot path. `getAuditLogs` / `getKeyUsageStats` are not audited and require `keyId` (no tenant-wide query).
- Improvement: audit in the service layer (or an aspect) with outcome and error code; one row per call; async/batched writer; tenant-wide query with pagination.
- Benefit: complete, trustworthy audit trail.

**CR-010 — MEDIUM — Security**
- Class: `CryptoService#mapAlgorithmSpecToRsaPadding` (L419-432).
- Current: `RSAES_PKCS1_V1_5` allowed; unknown spec **silently** falls back to OAEP-SHA-256 with a warning; the spec is not validated against the key spec (an EC key with an RSA spec fails deep in `KeyFactory`).
- Problem: PKCS#1 v1.5 encryption is Bleichenbacher-prone; silent fallback hides client errors and can cause encrypt/decrypt algorithm mismatches.
- Improvement: reject unknown specs (400), validate against `AlgorithmMapper.keySpecToEncryptionAlgo`, deprecate PKCS1 v1.5 (feature flag).

**CR-011 — MEDIUM — Security**
- Class: `CryptoService#serializeContext` (L410-417).
- Current: encryption context is serialized as `k=v&k2=v2`.
- Problem: not injective: `{"a":"1&b=2"}` and `{"a":"1","b":"2"}` give the same AAD, which weakens context binding. The key id / version id are not part of AAD.
- Improvement: length-prefixed canonical encoding (new format version, see US-KMS-022); keep legacy decode for existing ciphertexts.

**CR-012 — LOW — Security**
- Class: `KeyManagementService#importKeyMaterial` (≈L1026): `Arrays.equals` on import token (not constant-time); token stored in clear (CR-002). Use `MessageDigest.isEqual`.

**CR-013 — MEDIUM — Security**
- Class: `KeyPolicyService#revokeGrant` (L134-143), `#retireGrant`; `#createGrant` (L89), `#setKeyPolicy` (L44), `KeyManagementService#untagResource` (≈L927).
- Current: grants are looked up by `(tenant, grantId)` ignoring the `keyId` of the URL; `createGrant`/`setKeyPolicy`/`untagResource` never check that the key exists; `createGrant` does not validate operations vs a whitelist nor grantee principal.
- Problem: operations on the wrong key id succeed; orphan grants/policies; `listRetirableGrants` splits `operations` on `","` (L222) although `createGrant` stores a JSON array → returns garbage operation names.
- Improvement: check key existence/status, enforce `grant.keyId == keyId`, validate operations against `IKmsActionType`, fix the retirable-grants mapping.

### 2.2 Functional bugs

**CR-020 — HIGH — Bug**
- Class: `SigningService#sign/verify/generateMac/verifyMac`, `DataKeyService#generateDataKey/generateDataKeyPair`, `KeyManagementService#rotateKey`.
- Current: `rotateKey` creates a new `KmsKeyVersion` and updates `currentVersionId`, but the `KmsKey.keyMaterial/publicKey` columns keep the **first** material. Sign, MAC, data-key generation and verify read `kmsKey.getKeyMaterial()/getPublicKey()`, whereas encrypt/decrypt read the version row.
- Problem: rotation has no effect on signing, MAC or data-key KEK; `SignResponse.keyVersionId` reports the current version although the first material was used; `verify` cannot use the version that signed; data keys wrapped with v1 report no version.
- Improvement: single source of truth for material = `KmsKeyVersion`; all operations resolve the version (current for write operations, requested/embedded for read operations) and return the real version id.

**CR-021 — HIGH — Bug**
- Class: `KeyManagementService#createKey` (L121-122, 143-144), `KmsKey#hasImportedMaterial` (L580), `#getParametersForImport`, `#importKeyMaterial` (L1048).
- Current: for `origin == EXTERNAL` the service still generates random material and stores it on the key and the version. `hasImportedMaterial()` = `EXTERNAL && keyMaterial != null && importToken == null` is therefore **true right after creation**, so `getParametersForImport` throws `ImportedMaterialExistsException` on a brand-new key. `importKeyMaterial` writes the imported bytes to `KmsKey.keyMaterial` only; encrypt/decrypt read `KmsKeyVersion.keyMaterial` (random, never replaced). Key type for imported material is not validated against `keySpec` (length for AES/HMAC, PKCS#8 for asymmetric).
- Problem: BYOK cannot complete, and if it did the imported key would never be used.
- Improvement: no material at creation for EXTERNAL keys; on import create/replace the version material, validate length/format, set `validTo`; `deleteImportedKeyMaterial` must also clear the version.

**CR-022 — HIGH — Bug**
- Class/method: `KeyManagementService#getPublicKey` (≈L770-783), `CryptoService#extractPublicKey` (L486-488).
- Current: `extractPublicKey` logs "not fully implemented" and returns `new byte[0]`; the service passes `key.getKeyMaterial()` (the private key).
- Problem: `GET public key` returns an empty key for every asymmetric key, and nothing prevents calling it on symmetric keys.
- Improvement: return `KmsKeyVersion.publicKey` (X.509) for the requested/current version; reject symmetric/HMAC keys.

**CR-023 — HIGH — Bug**
- Class/method: `DataKeyService#generateDataKeyPair` (L107-163).
- Current: `KeyPairGenerator.getInstance("ECC")` — "ECC" is not a JCA algorithm name; curve is hard-coded to P-256/384/521 by substring (SECP256K1 unsupported); no `keyUsage`/`ENCRYPT_DECRYPT` check; the "with plaintext" response never returns the plaintext private key (only `privateKeyCiphertextBlob`); version id taken from `kmsKey` not from the wrapping version; wrapped blob has no envelope.
- Problem: every EC data key pair request fails with `GenerateKeyException`; RSA variant lacks the plaintext key that distinguishes it from the "WithoutPlaintext" variant.
- Improvement: reuse `CryptoService#generateKeyMaterial(keySpec)`; return plaintext private key in the plain variant; same checks as `generateDataKey`.

**CR-024 — HIGH — Bug**
- Class/method: `KeyManagementService#updateKeyRotation` (≈L660-703), `#updateKeyDescription` (L548-549), `KeyRotationService#rotateKeysForTenant` (L106).
- Current:
  - `key.getRotationEnabled() == request.getEnableRotation()` compares `Boolean` references (works only through cache identity/autoboxing luck; NPE when null).
  - disabling rotation on a key with no period throws "rotation period is required".
  - enabling rotation immediately calls `rotateKey` (surprising side effect, rejects non-ENABLED keys after having already saved the flag).
  - `updateKeyDescription` unconditionally executes `setRotationEnabled(request.getRotationEnabled())` and `setRotationPeriodInDays(...)`: a description-only update sends nulls, which either violates `nullable=false` or silently resets the period.
  - The job computes `baseDate.plusDays(key.getRotationPeriodInDays())`: NPE when period is null; the exception aborts the loop for **the whole tenant** (caught at tenant level).
- Improvement: null-safe `Boolean.TRUE.equals`, apply only provided fields, no implicit rotation, per-key try/catch in the job.

**CR-025 — MEDIUM — Bug**
- Class/method: `KeyManagementService#scheduleKeyDeletion` (L397-445), `KeyVersionService#disableKeyVersion` (L37-57).
- Current: scheduling deletion has no state guard (a key already in `PENDING_DELETION` gets its window reset; `PENDING_IMPORT` accepted); the material check happens after the status mutation; disabling a version has no guard — the **current** version can be disabled, after which `EncryptionService#encrypt` silently falls back to "last enabled version" (L58-65), possibly an old one; there is no rule "at least one enabled version".
- Improvement: explicit transition table (see US-KMS-015), reject disabling the current version (or force a new current version).

**CR-026 — MEDIUM — Bug**
- Class/method: `KeyManagementService#deleteKey` (L1117-1137).
- Current: deletes versions, aliases, tags, key; **not** grants, policy, custom-store association; no audit entry from the job; no zeroization.
- Problem: orphan grants/policies stay (and, because of the cache issue CR-040, may keep being served). A key referenced by a `TokenConfig` (see `TokenConfigService` L179: `kmsKeyId`) can be scheduled for deletion without any in-use check **[VERIFY]**.

**CR-027 — MEDIUM — Bug**
- Class: `KeyExpiryNotificationService` (L71-110), `KmsKey#isEnabled`, `EncryptionService`.
- Current: `warningThreshold` is computed but unused; the query is `ValidToBefore(now)` (already expired keys, not "expiring soon"); `sendNotification` is an empty method (body commented out). `isEnabled()` ignores `validTo`; crypto services never check `validTo` of key or version.
- Problem: expiry model (`KEY_MATERIAL_EXPIRES`) is stored but not enforced and no warning is ever sent.

**CR-028 — MEDIUM — Bug**
- Class: `KeyManagementService#createAlias` (L787-822), `#updateAlias`, `#deleteAlias`, `#updateKeyDescription` (L551-575).
- Current: duplicate alias raises `KeyAliasNotFoundException`; no alias format validation, while `resolveKeyId` expects an `alias:` prefix; `updateAlias`/`deleteAlias` do not update the denormalized `KmsKey.primaryKeyAlias`; `updateKeyDescription` **re-targets an existing alias that belongs to another key** without any check; alias creation on a key `PENDING_DELETION` is allowed.
- Improvement: dedicated `AliasAlreadyExistsException`, format validation, single place maintaining the primary alias, refuse alias hijack unless explicitly requested via `updateAlias`.

**CR-029 — MEDIUM — Bug**
- Class: `KeyManagementService#listKeys/listAliases/listResourceTags/listKeyRotations` (L308-309, 858, 943-944, 1164) and `RepoHelper.resolvePageable`.
- Current: `Integer.parseInt(nextToken)` — a malformed token → `NumberFormatException` → HTTP 500; tokens are plain page numbers (guessable, unstable under inserts, negative values accepted by `PageRequest` → `IllegalArgumentException`).
- Improvement: validate/decode the token (opaque Base64 of page+sort), `InvalidPaginationTokenException` (already exists, unused).

**CR-030 — MEDIUM — Bug**
- Class: `EncryptionService#decrypt` (L100-172), `CiphertextEnvelope`.
- Current: envelope = `<versionId>\0<ciphertext>`; `unwrapVersionId` takes the first `0x00` byte in the blob, so a legacy/raw ciphertext containing a zero byte is mis-parsed; `VERSION_PREFIX` constant is unused. Data-key blobs (`generateDataKey`) have **no** envelope, so decrypting them goes: version null → current version → fail → loop over **all enabled versions** with `catch (Exception ignored)` — works by brute force, fails if the original version is disabled, and masks genuine errors. Every failure is wrapped in `DecryptionException`, hiding `CryptBadTagException` vs `InvalidCipherTextException` semantics.
- Improvement: explicit magic + version + length framing; data keys use the same envelope; no brute-force fallback for enveloped blobs; typed error mapping.

**CR-031 — MEDIUM — Bug**
- Class: `EncryptionService#reEncrypt` (L199-203): throws `ReEncryptNotImplementedException`; controller audits `RE_ENCRYPT` only on success. API is advertised but unusable; it is the natural tool to migrate data after rotation/BYOK.

**CR-032 — MEDIUM — Bug**
- Class: `MultiRegionService#replicateKey` (≈L46-107).
- Current: a replica is a second `KmsKey` row in the same DB/tenant with a copy of `keyMaterial`, but **no `KmsKeyVersion`** is created, whereas encrypt/decrypt require version rows → replicas are unusable (`NoActiveVersionException`). The region is a string label; there is no real second region.
- Improvement: either drop/hide the feature (not relevant to a single-deployment WAMS) or create version rows; see gap analysis.

**CR-033 — LOW — Bug**
- `ListKeysResponse.totalGrantCount` (`KeyManagementService#listKeys` L338) is a tenant-wide count recomputed on every page and unrelated to the page content; `describeKey(grantTokens)` parameter is ignored; `tagResource` does not check duplicates (unique constraint → 500) nor a maximum number of tags; `getKeyRotationStatus` and `listKeyRotations` do not distinguish imported/primary versions.

### 2.3 Concurrency, transactions, caching

**CR-040 — HIGH — Bug / Security / Performance**
- Class: `KmsKeyRepository`, `KmsKeyVersionRepository`, `KmsKeyPolicyRepository`, `KmsKeyGrantRepository`, `KmsAliasRepository`, `CacheConfig`.
- Current: repository query methods are annotated `@Cacheable` (Caffeine, 30 min, 10 000 entries) but only the `delete*` methods have `@CacheEvict`. `save()` never evicts.
- Problems:
  1. `listKeys` result (`Page<KmsKey>` keyed by tenant+Pageable) is stale for up to 30 minutes after create/delete/disable.
  2. Cached entities are **detached mutable objects** that services mutate in place (`key.setKeyStatus(...)`) before `save`; if the transaction rolls back, the cache keeps the unsaved state; with several nodes, other nodes serve the old status (a disabled key or revoked grant stays usable for ≤30 min; a key whose deletion was cancelled can still be seen as `PENDING_DELETION` by the deletion job on another node).
  3. `findByTenantAndKeyStatusAndRotationEnabled` is cached for 30 min, so the rotation job may read a stale list; `findByTenantAndKeyStatusAndDeletionDateBefore(…, now)` uses `now` in the key: unique each time → never hits, fills the cache.
  4. Configuration mismatch: `key-service.yml` selects the Hazelcast JCache provider, but `CacheConfig` defines a `CaffeineCacheManager` bean that takes precedence, so caches are **per-node, local, and never invalidated across nodes**. The Hazelcast setting is dead configuration (or a half-finished intent to share the cache).
  5. Cache entries hold plaintext key material in heap (accepted only if CR-002 is addressed and entries are short-lived).
- Improvement: remove repository-level caching of mutable entities; cache immutable, security-neutral read models (or parsed keys, see CR-052) with eviction on every write and, for multi-node, short TTL (≤ a few seconds) or cluster invalidation.

**CR-040b — MEDIUM — Bug (found during US-KMS-005, NOT fixed)**: the same pattern exists outside the key domain. `PasswordInfoRepository` caches `findByUserIdAndAuthTypeOrderByCreateDateDesc`, `findByStatusAndAuthType`, `getPasswordInfosByUserIdAndValidStatus` for 30 minutes and only the `@Modifying` queries evict; `save()` of a new password/OTP does not, so a freshly generated OTP/password may be invisible to the next verification for up to 30 minutes (and per node). `AccessTokenRepository` (evicts only on its bulk deactivate), `TenantRepository` (`tenantLookup`: a disabled tenant stays enabled for ≤30 min), `AccountRepository`, `PasswordConfigRepository`, `PEBConfigRepository`, `TokenConfigRepository` have the same exposure. Suggested follow-up story: apply the US-KMS-005 treatment to these repositories (needs confirmation because it changes login/token behavior).

**CR-041 — MEDIUM — Concurrency**
- Class: `KmsKey`, `KmsKeyVersion` (no `@Version`), `KeyManagementService#rotateKey`, `KeyRotationService`, `KeyDeletionService`.
- Current: no optimistic locking; two nodes running the daily job (the Quartz JDBC store is configured **without** `org.quartz.jobStore.isClustered=true`, so each node runs its own scheduler over the same tables: duplicate firing is likely with more than one instance) or a manual rotate concurrent with the job can create two versions and overwrite `currentVersionId`; `disableKey` vs `scheduleKeyDeletion` vs `cancelKeyDeletion` are last-write-wins.
- Improvement: `@Version` on `KmsKey`, state transition checks inside the transaction, job selects with `FOR UPDATE SKIP LOCKED` or Quartz `@DisallowConcurrentExecution` + clustered store.

**CR-042 — MEDIUM — Transactions / Performance**
- Class: `EncryptionService`, `SigningService`, `DataKeyService`, `CryptoService`, `KeyManagementService` — class-level `@Transactional` (read-write) everywhere, including pure read paths (encrypt/decrypt/sign/verify/describe/list).
- Problem: every crypto call opens a read-write transaction and holds a pooled connection during CPU-bound crypto work (RSA-4096 private-key operations are tens of ms); no `readOnly=true`; `CryptoService` is `@Transactional` although its crypto methods do not touch the DB.
- Improvement: `@Transactional(readOnly = true)` on read paths, no transaction on pure crypto, short transactions for writes.

**CR-043 — LOW — Concurrency**
- `AppConfig` exposes `HashMap` beans (`pebEncriptorMap`, `digestEncriptorMap`, `passwordEncriptorMap`, `messageMap`) shared between threads without synchronization → use `ConcurrentHashMap` or Caffeine.

### 2.4 Performance and resources

**CR-050 — MEDIUM — Performance**
- `CryptoService#getPebEncryptor/getDigestEncryptor/getPasswordEncryptor` (L144-170, L64-120): each call does an uncached repository lookup (twice with default tenant fallback) and **builds a new Jasypt `Pooled*` encryptor/digester** (pool initialisation, provider lookup) per request. Cache the built encryptor per tenant/config version.

**CR-051 — MEDIUM — Performance**
- `KeyManagementService#listKeys` (and other list methods) load full `KmsKey` entities including `@Lob` key material (`@Lob` is eager by default for `byte[]` columns) just to display metadata; `totalGrantCount` adds an unrelated `COUNT`; page `Page<>` performs a count query. Use projections without material; drop the tenant-wide grant count from the list.

**CR-052 — MEDIUM — Performance**
- `CryptoService` re-parses key bytes on every call (`KeyFactory.generatePrivate/generatePublic` for RSA/EC, `new SecureRandom()` at L284, L371, L499). Use one shared `SecureRandom` and a small bounded cache of parsed `Key` objects per `(tenant, keyId, versionId)` with eviction on version state change.

**CR-053 — LOW — Performance**
- `KmsAuditLogRepository.getUsageStatsByTenantAndKeyId` scans the audit table (`count(case…)` per key) for each stats call; audit table is unbounded (no retention). Maintain counters on the key (or a rollup table) and add retention.

**CR-054 — MEDIUM — Performance**
- Quartz services (`KeyRotationService`, `KeyDeletionService`, `KeyExpiryNotificationService`, `PasswordExpiredService`) load all tenants then run one query per tenant (cached – see CR-040) and process entities (with key material) one by one. Use a single cross-tenant query returning ids; process each key in its own short transaction.

### 2.5 Architecture and maintainability

**CR-060 — MEDIUM — Refactoring**
- `KmsController` (1 550 lines, 63 endpoints): every method repeats `try { tenant = …; keyId = resolveKeyId(…); … auditService.logAction(…) } catch (Throwable) { getBackExceptionResponse }`. `resolveKeyId` sits **outside** the `try` in several methods (`getAuditLogs`, `getKeyUsageStats`, `validateKey`), so its `NullIdentifierException` bypasses the controller's error mapping. `catch (Throwable)` also catches `Error`s. Centralize with an aspect/`@ControllerAdvice` and a single `KeyContext` argument resolver (tenant, principal, ip, resolved key id).

**CR-061 — LOW — Refactoring**
- `DataKeyService#resolveKeyId` lives in the data-key service although it is an alias/WRN resolver used by everything; `wrn:` input takes the last `:` segment without validating tenant/type (lookups remain tenant-scoped, so no leak, but a WRN of another account silently resolves to the same id). Move to a `KeyIdResolver`, validate WRN with the existing `WrnBuilder`.

**CR-062 — LOW — Refactoring**
- `KmsDtos.java` (2 556 lines, ~100 nested classes) and `KmsServiceApi.java` (761 lines) are monolithic; split by domain (keys, crypto, grants, aliases, audit).

**CR-063 — MEDIUM — Refactoring**
- JPA entities use Lombok `@Data` (`KmsKey`, `KmsKeyVersion`, `KmsAuditLog`): `equals/hashCode/toString` over all fields (including `byte[]` and the lazy `customKeyStore` association → `LazyInitializationException` on `toString`/`hashCode`), no `@Version`. Replace with `@Getter/@Setter` and id-based `equals/hashCode`, `@ToString.Exclude` on secrets.

**CR-064 — LOW — Refactoring (dead code)**
- `RandomKeyController` is entirely commented out; `ILicenseService` and `IKmsServiceApi` have no implementation/usage; `CiphertextEnvelope.VERSION_PREFIX` unused; commented blocks in `SecurityConfig` and `KeyExpiryNotificationService`; `c3p0` dependency declared in `03-kms-starter-parent/pom.xml` with no c3p0 configuration in `key-service.yml` (Spring Boot uses Hikari defaults) — the dependency looks unused.

**CR-065 — MEDIUM — Extensibility**
- `CustomKeyStoreService` + `simulation/SoftwareHsmInstance` + `ExternalKeyProxyInstance`: pure in-memory simulation (`ConcurrentHashMap` of keys, `connect(passwordHash)` accepts any non-empty value, state lost at restart and not shared between nodes). No encrypt/decrypt/sign path ever routes through a key store, so `KmsKey.keyStoreId` has no functional effect. There is no `CryptoProvider`/`KeyStore` interface; `CryptoService` mixes JCA primitives, Jasypt helpers, audit counters and import logic in one 580-line class.
- Improvement: introduce a small `CryptoProvider` SPI (software JCA implementation first) and a `KeyMaterialStore` abstraction; drop or clearly mark the simulation.

**CR-066 — LOW — Maintainability**
- `KmsExceptionHandler#processUnmanagedException` performs a synchronous Feign call and email send inside the exception path and includes the raw exception message in the mail; make it async and sanitize.

---

### 2.6 Configuration findings (from `key-service.yml`)

**CR-075 — HIGH — Security (cross-module, found during US-KMS-008)**: the filter skips JWT authentication for any request carrying a valid HMAC (`X-Auth-Message` + `X-Auth-Signature`) computed with `app.feign.shouldNotFilterKey`. That key defaults to the literal `++SHOULD_NOT_FILTER$` and is set to the same literal in `00-root/01-docker/config-files/application.yml` and in the config-service YAMLs. Anyone who reads the repository can forge a valid signature (the message is not bound to method, path, time or nonce, so a signature is also replayable forever, and the comparison is not constant-time). KMS only mitigates this when `app.security.strict-perimeter=true` is enabled **and** the key is rotated. Fix belongs in `service-stack` (bind message to request + timestamp, constant-time compare) and in configuration (secret value per environment) — tracked in US-KMS-034.

**CR-070 — HIGH — Security**: the JWT `secretKey` and Feign `internal-key` are static values in a YAML file in the repository tree; no rotation, no secret store, and no master-key setting exists for key-material protection (CR-002). Move to environment/secret manager; support rotation.

**CR-071 — MEDIUM — Operations**: `ddl-auto: update` with Flyway disabled means schema evolution is applied by Hibernate at startup. Every schema change proposed in the stories (`@Version`, encrypted columns, usage table) must be delivered as Flyway migrations (`migration/01-dev` exists) and `ddl-auto` set to `validate` outside dev.

**CR-072 — MEDIUM — Persistence**: on PostgreSQL, `@Lob byte[]` maps to `oid` large objects in Hibernate (access needs a transaction; plain row deletes leave orphan large objects). Key material (a few KB) should be `bytea` — relevant to US-KMS-007/032 and US-KMS-025 (reading a `@Lob` outside a transaction fails, so "no transaction" must not apply to paths that load material).

**CR-073 — MEDIUM — Concurrency**: Quartz JDBC store not clustered (see CR-041); `overwrite-existing-jobs: false` means a cron changed in code is not applied to already persisted triggers.

**CR-074 — LOW — Logging**: INFO level written to `kms.log`, so the credential logging of CR-005 is persisted on disk, not only on stdout.

## 3. Mapping findings → stories

See `03-ENHANCEMENT-USER-STORIES.md`; each story references the finding ids above.
