# 03 — Enhancement User Stories (KMS Core)

Conventions
- Paths are relative to `01-kms-core`. Packages are `eu.isygoit.*`; **no new package** unless stated.
- "CR-xxx" = finding in `01-CODE-REVIEW.md`.
- Existing public APIs (`KmsServiceApi` routes and DTO field names) are preserved unless the story says "breaking" explicitly (see `04-TARGET-IMPLEMENTATION-PLAN.md`).
- Each story is sized to be implemented in one Claude Code session (one story at a time, tests first per project rules).
- No new Maven dependency is required by any story. Where one would help, it is flagged "needs confirmation".

Status legend: NOT STARTED · IN PROGRESS · IMPLEMENTED · BLOCKED · DEFERRED

| Story | Status | Note |
|---|---|---|
| US-KMS-001 | IMPLEMENTED — confirmed | Reduced scope: API never leaked the key; `KeyPairMaterial` hardened |
| US-KMS-002 | IMPLEMENTED — confirmed | Secrets out of logs; `@ToString.Exclude` on DTOs/entities |
| US-KMS-003 | IMPLEMENTED — confirmed | `CryptoService` no longer swallows errors |
| US-KMS-004 | IMPLEMENTED — confirmed (partial) | Client claims switch + trusted-caller mode (X-API-KEY = internal key); default keeps legacy |
| US-KMS-005 | IMPLEMENTED — confirmed | Key-domain repository caches removed (CR-040b: password/token/tenant caches not treated) |
| US-KMS-006 | IMPLEMENTED — confirmed (partial) | Evaluator + aspect (keys, aliases, envelope decrypt), grant validation, service-key owner rule; observe-only by default |
| US-KMS-007 | IMPLEMENTED — confirmed (partial) | Encryption at rest via JPA converter + master key; transparent until configured. Awaiting confirmation |
| US-KMS-008 | IMPLEMENTED — confirmed | Strict perimeter + CORS behind flags, legacy defaults kept |
| US-KMS-009 | IMPLEMENTED — confirmed | Limits in `KmsDtos`/`KmsLimits`; deviations in story |
| US-KMS-010 | IMPLEMENTED — confirmed (partial) | Failures audited by `KmsAuditAspect`; success rows still from controller; sync writes |
| US-KMS-011 | IMPLEMENTED — confirmed (compat. variant) | Sign/verify/MAC version-aware; data keys follow rotation via synced key material; keys without `currentVersionId` use legacy key material (keeps `SigningServiceTest` valid) |
| US-KMS-012 | IMPLEMENTED — confirmed (partial) | BYOK flow fixed for symmetric/HMAC material; test `createByokKey` still to be fixed by removing its unused `generateKeyMaterial` stub (no decision yet) |
| US-KMS-013 | IMPLEMENTED — confirmed | Real `getPublicKey`; stub `extractPublicKey` removed |
| US-KMS-014 | IMPLEMENTED — confirmed | Rotation settings + job fixed (immediate rotation only if `applyImmediately=true`) |
| US-KMS-015 | IMPLEMENTED — confirmed (partial, compat. variant) | Guards + `@Version` on `KmsKey` (needs `ENTITY_VERSION` column outside ddl-auto) |
| US-KMS-016 | IMPLEMENTED — confirmed | Permanent deletion complete + in-use guard + job audit (guard at permanent deletion, not at scheduling) |
| US-KMS-017 | IMPLEMENTED — confirmed | Distinct KeyExpired error, notification window + once-per-date, audit warning; no e-mail yet |
| US-KMS-018 | IMPLEMENTED — confirmed | Alias uniqueness (409 exception), format, primary-alias sync, no hijack, no alias on PENDING_DELETION key |
| US-KMS-019 | IMPLEMENTED — confirmed | ReEncrypt composes decrypt + encrypt inside the service; no authorization (US-KMS-006 not done) |
| US-KMS-020 | IMPLEMENTED — confirmed | Envelope v2 for encrypt/decrypt behind a flag (default off); data-key blobs not done |
| US-KMS-021 | IMPLEMENTED — confirmed | EC fixed, plaintext private key added, checks added; test `generateEcKeyPair` updated at the user's request |
| US-KMS-022 | IMPLEMENTED — confirmed | AAD v2 (length-prefixed, key+version bound) tied to envelope v2 (flag, default off) |
| US-KMS-023 | IMPLEMENTED — confirmed | Strict RSA encrypt spec (unknown/PKCS1/SHA-1 refused by default); symmetric spec still mandatory |
| US-KMS-024 | N/A | Merged into US-KMS-011 |
| US-KMS-025 | IMPLEMENTED — confirmed | Read-only transactions on crypto/read paths, none on CryptoService |
| US-KMS-026 | IMPLEMENTED — confirmed | Parsed-key cache, shared SecureRandom, Jasypt encryptor cache |
| US-KMS-027 | IMPLEMENTED — confirmed | Malformed page token → InvalidPaginationTokenException; projections not done |
| US-KMS-028 | IMPLEMENTED — confirmed | Quartz clustered, no concurrent run, schedules configurable, rotation audited |
| US-KMS-029 | IMPLEMENTED — confirmed | Audit retention purge (off by default); usage counters not done |
| US-KMS-030 | IMPLEMENTED — confirmed (partial: only encrypt/decrypt use the provider; no HSM provider) |  |
| US-KMS-031 | IMPLEMENTED — confirmed (partial: no argument resolver / advice, see the story) |  |
| US-KMS-032 | IMPLEMENTED (not compiled; partial) — part a confirmed; part b: release N done (readers on versions, copy optional), column drop = release N+1, see the story |  |
| US-KMS-033 | IMPLEMENTED — confirmed | Unused interfaces, constant and c3p0 removed; multi-region gate (default on); RandomKeyController kept |
| US-KMS-034 | IMPLEMENTED — confirmed | Fail-fast switch for weak secrets; secrets still in YAML (needs your action) |

Stories 040 … 053 (AWS alignment) are tracked in `05-AWS-KMS-ALIGNMENT.md`.

Index

| Phase | Stories |
|---|---|
| 1 — Critical fixes and security | US-KMS-001 … 010 |
| 2 — Core functionality and lifecycle | US-KMS-011 … 019 |
| 3 — Cryptographic capabilities | US-KMS-020 … 023 |
| 4 — Performance and scalability | US-KMS-025 … 029 |
| 5 — Advanced capabilities and extensibility | US-KMS-030 … 033 |
| Phase 1 addition (defined after the YAML review) | US-KMS-034, schedule with US-KMS-008 |

(US-KMS-024 intentionally unused: merged into US-KMS-011.)

---

# Phase 1 — Critical fixes and security

**US-KMS-001 — Stop returning the private wrapping key on GetParametersForImport**

- **Status: IMPLEMENTED (reduced scope).** Verification showed the REST response (`GetParametersForImportResponse`) already exposes only the public key; the private key was only carried by the internal `ImportParametersResponse`. Implemented: `KeyPairMaterial.privateKey` is `@JsonIgnore`d and `toString` is redacted. The planned DTO retyping was not done (no benefit, internal type).
- Priority: LOW (was CRITICAL)
- Category: Security
- Current situation: `KeyManagementService#getParametersForImport` returns `ImportParametersResponse.wrappingKey` of type `KeyPairMaterial(privateKey, publicKey)`; Jackson serializes the private key (CR-001).
- User story: As a tenant security officer, I want the import parameters to expose only the public wrapping key, so that the BYOK material I wrap can only be unwrapped by the KMS.
- Functional requirements:
  - The response contains `keyId`, `wrappingPublicKey` (X.509, Base64), `wrappingKeySpec`, `importToken`, `validTo`.
  - The private part is never serialized in any response, log or exception message.
  - Backward compatibility: keep the `wrappingKey` JSON property name but make its type a public-only object `{ "publicKey": "…" }`.
- Technical implementation suggestions:
  - Add `WrappingPublicKey` nested DTO in `KmsDtos`; change `ImportParametersResponse.wrappingKey` type; build it from `wrappingKey.publicKey()`.
  - Mark `KeyPairMaterial.privateKey` with `@JsonIgnore` as a safety net (record component annotation) and override `toString` to redact.
  - Dependencies: none (do first). Operational: keys for which parameters were already issued must be re-issued (call the endpoint again) — document in migration notes.
- Acceptance criteria:
  - Given an EXTERNAL key, when `GET import parameters` is called, then the JSON body contains no private key material and the public key parses as a valid RSA X.509 key.
  - Given the KMS serializes any `KeyPairMaterial`, when the object is converted to JSON or `toString`, then the private key is absent/redacted.
- Estimated complexity: S

**US-KMS-002 — Remove secrets from logs and generated `toString`**

- Priority: CRITICAL
- Category: Security
- Current situation: generated passwords/OTP are logged at INFO in `PasswordController` (L58, L80) and `PublicPasswordController` (≈L236); request DTOs with `password` are logged via `@Data#toString`; `KmsKey`/`KmsKeyVersion` `@Data` expose key bytes (CR-005).
- User story: As a platform operator, I want no credential or key to ever reach the logs, so that log access does not imply secret access.
- Functional requirements:
  - No log statement prints a password, OTP, QR code value, token, key material or import token.
  - `toString` of DTOs/entities holding secrets never includes them.
- Technical implementation suggestions:
  - Edit the log statements to log ids only (tenant/user/auth type).
  - `@ToString.Exclude` on `password`, `keyMaterial`, `privateWrappingKey`, `importToken`, `publicKey` (not secret but large) in `MatchesRequestDto`, `AccessRequestDto`, `CheckPwdRequestDto`, `GeneratePwdRequestDto`, `KmsKey`, `KmsKeyVersion`; same for DTOs carrying `plaintext`/`ciphertextBlob`/`plaintext` data key responses in `KmsDtos`.
  - Replace `log.info("Call … {}", requestDto)` by explicit fields.
  - Dependencies: none.
- Acceptance criteria:
  - Given a password generation request, when the endpoint is called, then no log line contains the generated value.
  - Given a `KmsKey` with material, when `toString()` is called, then the output contains no key bytes.
  - Given a repository-wide search for `getKey()`/`getPassword()` inside log calls, then there is no match.
- Estimated complexity: S

**US-KMS-003 — Crypto primitives must fail loudly (no empty-array fallbacks)**

- Priority: CRITICAL
- Category: Bug Fix
- Current situation: `CryptoService#encryptData` returns `new byte[0]` on any failure and for empty plaintext; `generateDataKey` returns `Map.of()`; `decryptKeyMaterial` returns an empty array (CR-003).
- User story: As a service integrating with the KMS, I want an encryption failure to produce an error, so that I never persist a ciphertext that cannot be decrypted.
- Functional requirements:
  - Any encryption/data-key failure raises a typed exception mapped to a non-2xx response.
  - Empty plaintext is either encrypted into a valid ciphertext (preferred) or rejected with a clear 400 — never an empty ciphertext.
  - A response never contains an empty `ciphertextBlob`.
- Technical implementation suggestions:
  - `CryptoService#encryptData`: remove the `try/catch` that returns empty; rethrow as `EncryptionException` (existing) preserving cause; remove the early `return new byte[0]`.
  - `generateDataKey` (ICryptoService, unused by services today — verify usages, otherwise delete); `decryptKeyMaterial`: throw `ImportKeyMaterialException`.
  - `EncryptionService#encrypt`: let `KeyNotFound/AsymmetricKeyMissingPublicKey` exceptions pass (do not wrap in `EncryptionException`).
  - Dependencies: none.
- Acceptance criteria:
  - Given an invalid AES key length, when `encryptData` is called, then `InvalidKeyLengthException` is thrown and no envelope is produced.
  - Given an empty plaintext, when encrypt is called, then the response decrypts back to an empty plaintext (or HTTP 400 if rejection was chosen).
  - Given an RSA key spec but a corrupted public key, when encrypt is called, then HTTP error is returned and nothing is audited as success.
- Estimated complexity: S

**US-KMS-004 — Remove client-controlled privileges from the public access endpoint**

- Priority: CRITICAL (downgrade to HIGH if service-to-service authentication is confirmed upstream — verify first)
- Category: Security
- Current situation: `PublicPasswordController#getAccess` uses `AccessRequestDto.isAdmin` and `authorities` from the request body when building access and authority tokens (CR-006).
- User story: As an IAM owner, I want the admin flag and authorities of a minted token to come from the identity store, so that a user cannot self-grant privileges.
- Functional requirements:
  - `isAdmin` and `authorities` in the request are ignored (or rejected when present) unless the caller authenticated as a trusted service principal.
  - Admin flag and authorities are resolved server-side (IMS via the existing Feign client, or a stored account attribute).
  - The behavior is configurable per environment to ease migration (`app.kms.access.trust-client-claims=false` default).
- Technical implementation suggestions:
  - `PublicPasswordController#getAccess`, `AccessRequestDto` (keep fields, mark deprecated), `ITokenBuilderService` callers, `ImsAppParameterService`/Feign for account authorities.
  - Add `app.kms.access.*` to `AppProperties`.
  - Dependencies: coordinate with IMS API (outside this module). Breaking for clients relying on the claims → see plan.
- Status: IMPLEMENTED — confirmed (partial). `PublicPasswordController#getAccess` now takes the admin flag and the authorities through `effectiveAdminFlag`/`effectiveAuthorities`, driven by `app.kms.access.trust-client-claims`. **Default is true (not false as in D-12)** because identity-service calls this endpoint after authenticating the user and sends exactly these claims: ignoring them by default would issue non-admin tokens without authorities to every user. With `true` each use of a client-supplied admin flag/authorities is logged as a warning (audit trail of who relies on it); with `false` the admin flag is forced to false and the authorities to an empty list (both logged when they were sent). **Not done:** server-side resolution of admin flag and authorities from the identity store (needs an IMS endpoint/Feign call that this module does not have), distinguishing a trusted service principal from a normal user (the endpoint is public). Switch to `false` only after identity-service stops depending on the claims or the server-side lookup exists. **Update (P1):** `app.kms.access.require-trusted-caller` (default false): when true and trust-client-claims=true, the claims are honored only if the caller sends `X-API-KEY` equal to this service `app.feign.api.internal-key` (what identity-service sends through `SmartAuthInterceptor`); any other caller gets no admin flag and no authorities. Recommended once identity-service is confirmed to send the key.
- Acceptance criteria:
  - Given valid credentials and `isAdmin=true` in the body, when `/access` is called by a normal user, then the issued token is not admin.
  - Given a trusted service principal calls with the same body, when trust-client-claims is enabled, then the claims are honored and audited.
- Estimated complexity: M

**US-KMS-005 — Make caching safe (no stale keys, grants or versions)**

- **Status: IMPLEMENTED.** All `@Cacheable`/`@CacheEvict` removed from `KmsKeyRepository`, `KmsKeyVersionRepository`, `KmsKeyPolicyRepository`, `KmsKeyGrantRepository`, `KmsAliasRepository`, `KmsTagRepository`, `CustomKeyStoreRepository` (40 annotations), and the 7 matching cache registrations removed from `CacheConfig`. Key state, versions, policies, grants, aliases, tags and key stores are now always read from the database (a short-TTL, evicted cache for *parsed keys* is US-KMS-026). Not changed on purpose: the Hazelcast `spring.cache.jcache.provider` line in `key-service.yml` (outside the module; has no effect because `CacheConfig` defines the manager) and the caches of the password/token/tenant domain (see CR-040b).

- Priority: HIGH
- Category: Bug Fix
- Current situation: `@Cacheable` on `KmsKeyRepository`, `KmsKeyVersionRepository`, `KmsKeyPolicyRepository`, `KmsKeyGrantRepository`, `KmsAliasRepository`; only `delete*` evict; cached entities are mutable and mutated in place; `listKeys` pages and job queries are cached 30 minutes (CR-040).
- User story: As a tenant admin, I want disabling a key, revoking a grant or cancelling a deletion to take effect immediately on every node, so that security decisions are never delayed or reversed by a cache.
- Functional requirements:
  - After any write to key, version, alias, policy or grant, subsequent reads on the same node return the new state.
  - On a multi-node deployment the maximum staleness is bounded and configurable (default ≤ 5 s) and never applies to authorization/state decisions (status, grants, policy).
  - Job queries (rotation, deletion, expiry) always read the database.
- Technical implementation suggestions:
  - Remove `@Cacheable` from list/page/job methods (`findByTenant`, `findByTenantAndKeyStatusAndRotationEnabled`, `…DeletionDateBefore`, `…ValidToBefore`, `findById`).
  - For `findByTenantAndKeyId` & co: either remove the cache (preferred while CR-002 is open) or move caching to a read-model/parsed-key cache in the service layer (US-KMS-026) with explicit eviction on every write (`@CacheEvict`/`@CachePut` in services) and TTL from `app.kms.cache.*` (default lowered to seconds for key state).
  - Never return a cached managed/detached entity that services mutate: return copies or immutable views.
  - Configuration: `key-service.yml` sets the Hazelcast JCache provider but `CacheConfig` builds a Caffeine manager, so caches are node-local. **Decision D-11**: remove the Hazelcast `spring.cache.jcache.provider` line; keep local Caffeine, with no caching of key state/authorization data and short TTL only for immutable read models. No shared cache.
  - Dependencies: none; US-KMS-026 builds on it.
- Acceptance criteria:
  - Given a key was read (cache warm), when it is disabled, then the next encrypt returns `DisabledKeyException`.
  - Given a key was created, when `listKeys` is called immediately, then the new key is listed.
  - Given a grant was revoked, when the next authorization check runs, then the grant is no longer honored.
  - Given a deletion was cancelled, when the deletion job runs right after, then the key is not deleted.
- Estimated complexity: M

**US-KMS-006 — Enforce key policies, grants and tenant roles at runtime**

- Priority: CRITICAL
- Category: Security
- Current situation: policies/grants are CRUD-only; no authorization check exists on any key operation; `ApiPermission` enforcement is commented out (CR-004, CR-013).
- User story: As a key owner, I want only the principals named in the key policy or an active grant to use or administer my key, so that other services and users of the tenant cannot use it.
- Functional requirements:
  - Every key operation maps to an action (`kms:Encrypt`, `kms:Decrypt`, `kms:Sign`, `kms:ScheduleKeyDeletion`, `kms:PutKeyPolicy`, …) from `IKmsActionType`.
  - Decision order: explicit deny in policy → allow in policy (principal match) → active, non-expired, non-revoked grant covering the operation → tenant administrator role → deny.
  - Keys **without** a policy keep today's behavior under a compatibility flag `app.kms.authz.mode=permissive|enforce` (default `permissive` for the first release, then `enforce`); default policy created at key creation names the creator as key administrator and user.
  - Denials return HTTP 403 and are audited (US-KMS-010).
  - Grants validate that the key exists, that `grant.keyId` matches the path, and that operations are in the allowed set; revoke/retire check key binding (CR-013).
  - Principal comes from `requestContextService().getCurrentContext().getSenderUser()` (and service identity when available).
- Technical implementation suggestions:
  - New `IKeyAuthorizationService` / `KeyAuthorizationService` in `service` / `service.impl`; extend `KeyPolicyValidator` with an evaluator reusing its JSON parsing.
  - Call it from the service layer (`EncryptionService`, `SigningService`, `DataKeyService`, `KeyManagementService`, `KeyVersionService`, `KeyPolicyService`) before any state change/crypto; pass a small `KeyAccessContext` (tenant, principal, ip) built by the controller argument resolver (see US-KMS-031).
  - Fix `KeyPolicyService#createGrant/revokeGrant/retireGrant/listRetirableGrants` (JSON operations parsing).
  - Dependencies: US-KMS-005 (no stale grants), US-KMS-010 (audit denials).
- Status: IMPLEMENTED — confirmed (partial). New `IKeyAuthorizationService`/`KeyAuthorizationService` (decision order: explicit Deny in the key policy, Allow in the policy, active grant covering the operation, tenant administrator, otherwise deny; principals accepted as `user`, `user@tenant`, `*`, `{"wams"|"AWS": ...}`; actions `kms:*`, `kms:Name`, `kms:Prefix*`; statements with a `Condition` are ignored until US-KMS-046) and `KmsAuthorizationAspect` around every `KmsController` method that targets a key (alias resolved with `resolveKeyId`, tenant-level calls are not checked), running inside `KmsAuditAspect` (now ordered outermost) so that a refusal is audited with outcome `DENIED`. **Modes (`app.kms.authz.mode`): `off`, `permissive` = DEFAULT: the decision is computed, logged and audited as `WOULD_DENY` but the request is never blocked, `enforce` = HTTP 403.** Deviation from the story: the story's default `permissive` meant "keys without policy keep legacy behavior"; here that is the separate flag `app.kms.authz.allow-keys-without-policy` (default true) so that nothing is blocked until you choose `enforce`. `KeyPolicyService#revokeGrant` now refuses a grant that belongs to another key (404 `GrantNotFoundException`). The checks live at the controller, not in the services, because the principal is only available there; internal service-to-service calls to the services are therefore not checked. **Not done:** default policy created with each key (the creator as administrator/user): enable `enforce` only once your keys carry policies or grants, or accept that tenant administrators and keys without policy are the only ones allowed; `retireGrant`/`createGrant` JSON validation (CR-013 other points); service-layer enforcement; HTTP 403 body; Condition evaluation (US-KMS-046); alias-addressed endpoints are not checked. **Update (P1):** the aspect now also checks the alias endpoints (against the key the alias targets) and decrypt/re-encrypt without key id (key read from the v2 envelope); grants are validated (grantee required, known operations, Equals/Subset not combined) and a grant already revoked or retired is refused (GrantNotFoundException); service-managed keys are usable by svc:<service> only.
- Acceptance criteria:
  - Given a key whose policy allows only principal A to decrypt, when principal B calls decrypt, then HTTP 403 and an audit row with outcome `DENIED`.
  - Given B holds an active grant for `Decrypt`, when B decrypts, then success; after revocation, then 403.
  - Given `mode=permissive` and a key without policy, when any tenant principal encrypts, then success (legacy behavior) and a warning metric/log is emitted.
  - Given a grant id belonging to key X, when revoke is called with key Y in the path, then 404.
- Estimated complexity: XL (split in two sessions: evaluator + enforcement in crypto paths; then enforcement in admin paths + grants fixes)

**US-KMS-007 — Encrypt key material at rest under a master key**

- Priority: CRITICAL
- Category: Security
- Current situation: `KmsKey.keyMaterial`, `KmsKeyVersion.keyMaterial`, `privateWrappingKey`, `importToken` are stored in clear (CR-002).
- User story: As a security officer, I want stored key material to be encrypted under a master key that is not in the database, so that a DB leak does not disclose tenant keys.
- Functional requirements:
  - All secret columns are stored as `{masterKeyId, iv, ciphertext}` (AES-256-GCM, AAD = tenant + keyId + versionId).
  - Master key is loaded from configuration/secret store (`app.kms.master-key.*`), identified by an id to support future master key rotation.
  - Existing rows are migrated without downtime (read old clear format, write new on next save + a one-shot migration job); format is self-describing.
  - Plaintext material is decrypted only inside the crypto provider boundary and never cached beyond a few seconds (US-KMS-026).
- Technical implementation suggestions:
  - JPA `AttributeConverter<byte[], byte[]>` (`KeyMaterialConverter`) applied to the four columns — keeps entity API unchanged; converter delegates to a `MasterKeyService` (new class in `service.impl`) — this class is also the seam for the future HSM provider (US-KMS-030).
  - Remove the duplicate material on `KmsKey` after US-KMS-011 (single source = version).
  - Migration: one-shot Quartz/ApplicationRunner job reading rows with legacy format marker; DDL change only if column size must grow (GCM overhead 28+ bytes).
  - Dependencies: US-KMS-005 (do not cache decrypted entities). Needs decision: where the master key lives (env var/secret manager; `key-service.yml` currently holds static secrets, see CR-070) — **decision D-04**: master keys come from environment/secret-store variables (`app.kms.master-key.keys.<id>` = Base64 256-bit, `app.kms.master-key.active-id`), several ids allowed so the master key can be rotated by re-wrapping; no new dependency; an HSM-backed master key arrives later through the provider SPI (US-KMS-030). On PostgreSQL map the columns as `bytea` rather than `@Lob`/`oid` (CR-072).
- Status: IMPLEMENTED — confirmed (partial). `01-kms-jpa`: `model/converter/KeyMaterialProtector` (AES-256-GCM, format `'K''M''E'0x01 | idLen | masterKeyId | iv | ciphertext+tag`, the header is the AAD; values without the marker are legacy clear values, returned unchanged) and `KeyMaterialConverter` applied with `@Convert` to `KmsKey.keyMaterial`, `KmsKey.importToken`, `KmsKey.privateWrappingKey` and `KmsKeyVersion.keyMaterial` (entity API unchanged). `03-kms-starter-parent`: `config/MasterKeyConfig` reads `app.kms.master-key.keys.<id>` (Base64 256-bit) and `active-id`, validates them at startup, **fails fast** when the active id is missing/invalid or when the stored data cannot be decrypted with the configured keys (reads one row of each table), refuses to start without a key if `app.kms.master-key.required=true`, and, with `app.kms.master-key.migrate-on-startup=true`, rewrites every stored secret with the active master key (`rewriteKeyMaterial`/`rewriteSecrets` JPQL updates; also re-wraps after a master key rotation). **Without any master key configured nothing changes** (transparent, one warning at startup), so deployment is opt-in. Deviations: the AAD is the header (marker + master key id), not tenant/keyId/versionId (a JPA converter has no access to the entity); the columns stay `@Lob` (not changed to `bytea`, CR-072); the duplicate material on `KmsKey` is not removed (US-KMS-032). **Not done:** decrypted-material cache policy (US-KMS-026 caches parsed keys, not raw material), HSM-backed master key. Caution: once a master key is configured, rows are written protected; going back to no master key makes reads fail loudly (the marker is detected) instead of returning garbage.
- Acceptance criteria:
  - Given a created key, when the raw DB column is read, then it does not equal the plaintext material and starts with the format marker.
  - Given legacy clear rows, when the migration runs, then all rows are converted and encrypt/decrypt keep working for ciphertexts produced before the migration.
  - Given a wrong master key at startup, when the application starts, then it fails fast with a clear error.
- Estimated complexity: L

**US-KMS-008 — Harden the HTTP security perimeter**

- Priority: HIGH
- Category: Security
- Current situation: ambiguous `requestMatchers("**").permitAll()` before `anyRequest().authenticated()`; `allowedOrigins("*")`; dead commented blocks; unused `ApiPermissionRepository` injection (CR-007).
- User story: As a platform operator, I want an explicit, minimal list of public routes and restricted CORS, so that no private KMS route can be reached unauthenticated.
- Functional requirements:
  - Public: only `/api/v1/public/**` (as today) and Swagger/OpenAPI **only when the profile enables it**.
  - Everything else requires authentication.
  - CORS origins/methods/headers come from `app.cors.*` (default: none).
- **Implementation note (backward compatible):** the filter source shows `permitAll("**")` is not an open door (CR-007 reclassified). Because switching behavior cannot be verified without running the services, the strict mode is shipped behind `app.security.strict-perimeter` (default false = legacy) and CORS is configurable with legacy default `*` plus startup warnings. Flip the defaults once verified in dev/staging. The HMAC bypass with the default key (CR-075) is only warned about here; rotation is part of US-KMS-034.
- Technical implementation suggestions:
  - `SecurityConfig#securityFilterChain`: remove the `"**"` rule and the commented block; use `requestMatchers("/api/v1/public/**")`; conditional swagger matchers.
  - `WebMvcConfigurer#addCorsMappings`: read from `AppProperties`.
  - Dependencies: none. Verify against the gateway before release (public/private path assumptions).
- Acceptance criteria:
  - Given no token, when `/api/v1/private/kms/keys` is called, then HTTP 401.
  - Given an origin not in `app.cors.allowed-origins`, when a preflight is sent, then it is rejected.
  - Given the `prod` profile, when `/swagger-ui/**` is requested, then HTTP 401/404.
- Estimated complexity: S

**US-KMS-009 — Validate and bound inputs of crypto endpoints**

- **Status: IMPLEMENTED.** Deviations from the plan, imposed by existing tests/contracts: (1) limits are compile-time constants in `eu.isygoit.dto.KmsLimits` (4096 bytes of input per call per decision D-01), not `app.kms.*` properties — Bean Validation annotation attributes cannot be configurable and injecting a limit bean would change service/controller constructors; (2) `DecryptRequest.keyId` stays optional (required by existing `decrypt_Success` contract and by US-KMS-043); (3) `numberOfBytes` accepts 0 (existing `generateRandom_ZeroBytes_ShouldSucceed`), max 1024, negative/null rejected; (4) Base64 validity is **not** checked at DTO level (existing tests send non-Base64 values such as `"sig"`) — moved to US-KMS-044; (5) no global request-body cap (field-level bounds only).

- Priority: HIGH
- Category: Security
- Current situation: no Bean Validation on `EncryptRequest`, `DecryptRequest`, `SignRequest`, `GenerateMacRequest`, etc.; `numberOfBytes` unbounded (CR-008).
- User story: As an operator, I want malformed or oversized requests to be rejected with a 400 before any crypto work, so that the service is not exposed to NPEs or memory exhaustion.
- Functional requirements:
  - `keyId`, `plaintext`/`message`/`ciphertextBlob` mandatory; Base64 validity checked; encrypt/sign/MAC input ≤ `app.kms.max-input-bytes` (**decision D-01: default 4096 bytes**, AWS-compatible; larger data must use data keys) and decrypt ciphertext ≤ `app.kms.max-ciphertext-bytes` (default 6144); overall request body cap 64 KiB (`app.kms.max-request-bytes`); `numberOfBytes` 1-1024; `keySize` ∈ {128,192,256}; encryption context ≤ N entries and size.
  - Violations return HTTP 400 with a stable error code.
- Technical implementation suggestions:
  - Add `@NotBlank`, `@Size`, `@Min/@Max` in `KmsDtos`; add `@Valid` on `@RequestBody` parameters in `KmsServiceApi`; a small `Base64Validator` or checks in services before decoding; map `ConstraintViolationException` in `KmsExceptionHandler` if not already handled.
  - Dependencies: none.
- Acceptance criteria:
  - Given `numberOfBytes=-1` or `2000000`, when `generateRandom` is called, then HTTP 400.
  - Given `plaintext` missing, when encrypt is called, then HTTP 400 (not 500).
  - Given a 5 000-byte plaintext, when encrypt is called with default limits, then HTTP 400 and no crypto work performed; given a 10 MiB body, then HTTP 413.
- Estimated complexity: S

**US-KMS-010 — Complete, reliable audit trail**

- **Status: IMPLEMENTED (partial, backward-compatible).** Done: (1) new `KmsAuditAspect` (`@Around` on every public `ResponseEntity` method of `KmsController`) records one `FAILURE` row for each error response or escaping exception, with action derived from the method name (5 explicit overrides, unknown names skipped), key id/alias from the `keyId`/`aliasName` path variable or the request body, tenant/principal/ip from `RequestContextService`, duration, and an error code = exception class simple name (never the message) or `HTTP_<status>`; (2) `KmsController#getBackExceptionResponse` is overridden only to store that exception class name in a request attribute; (3) `IAuditService`/`AuditServiceImpl` gain `logAction(..., status, errorMessage, executionTimeMs)` running in `REQUIRES_NEW` (the 5-arg method is unchanged in signature and behavior: `SUCCESS`); (4) duplicate `GENERATE_RANDOM` audit removed; (5) `getAuditLogs` and `getKeyUsageStats` are now audited (new enum values `GET_AUDIT_LOGS`, `GET_KEY_USAGE_STATS`). No schema change (the columns already existed). **Not done / deviations:** success rows are still written by the controller (so `executionTimeMs` stays null for successes); writes are synchronous (async/batched writer not done: `@Async` would change `AuditServiceTest` timing and needs `@EnableAsync`; deferred to US-KMS-029/025); read operations are still audited (no `app.kms.audit.log-reads` switch); audit query still requires a `keyId` (tenant-wide listing not done); `DENIED` outcome comes with US-KMS-006; failures rejected by Bean Validation before the controller method (HTTP 400 on malformed bodies) are not audited.

- Priority: HIGH
- Category: Security
- Current situation: audit rows written from controllers after success with status `SUCCESS`; failures not recorded; `generateRandom` double-logged; synchronous insert; no tenant-wide listing (CR-009).
- User story: As a compliance officer, I want every key operation — successful, failed or denied — recorded once with its outcome, so that I can investigate incidents.
- Functional requirements:
  - One audit row per API operation with: tenant, principal, ip, action, key id (+version id when relevant), outcome (`SUCCESS|FAILURE|DENIED`), error code (no sensitive message), duration (`executionTimeMs` already exists).
  - Audit write must not slow the hot path (asynchronous, bounded queue; on queue overflow log a warning, never drop silently without a counter).
  - `GET audit logs` works with or without `keyId`, paginated; the audit read itself is audited.
  - Existing audit data remains readable.
- Technical implementation suggestions:
  - Move auditing from `KmsController` to an aspect (`@Around` on the service interfaces, annotation `@Audited(action=…)`) or a `HandlerInterceptor`; reuse `KmsAuditLog` fields `status`, `errorMessage` (populate with the exception class/code only).
  - `AuditServiceImpl#logAction` gets an `outcome` overload; use `@Async` with a dedicated executor and `REQUIRES_NEW`.
  - Remove the duplicated `logAction` in `KmsController#generateRandom`; stop auditing pure reads (`list*`, `describe*`) or make it configurable (`app.kms.audit.log-reads`).
  - Dependencies: US-KMS-031 (controller consolidation) is complementary; US-KMS-006 uses it for `DENIED`.
- Acceptance criteria:
  - Given a decrypt with a wrong context, when it fails, then exactly one audit row `FAILURE` with code `BAD_TAG` exists.
  - Given `generateRandom`, when called once, then one row exists.
  - Given a call made without `keyId`, when listing audit logs, then the tenant's rows are returned paginated.
  - Given the audit executor is saturated, when requests continue, then they still succeed and a counter/log records the overflow.
- Estimated complexity: M

---

# Phase 2 — Core functionality and lifecycle improvements

**US-KMS-011 — Make every cryptographic operation key-version-aware (single source of truth = version)**

- **Status: IMPLEMENTED (backward-compatible variant).** Done: `SigningService` now resolves versions (sign/generateMac use the current enabled version and report its real id; verify/verifyMac accept optional `keyVersionId` or try enabled versions, current first; legacy keys without version rows fall back to key material); signing algorithm checked against the key spec via `AlgorithmMapper` (`UnsupportedSignatureAlgorithmException`); additive `keyVersionId` on `VerifyRequest`, `VerifyResponse`, `VerifyMacRequest`, `VerifyMacResponse`, `GenerateMacResponse`, `GenerateDataKeyResponse`; `KeyManagementService#rotateKey` keeps `KmsKey.keyMaterial/publicKey` equal to the new current version. **Not done, deliberately:** `DataKeyService` still reads `kmsKey.getKeyMaterial()` — switching it to version rows would break the existing `DataKeyServiceTest` (no `KmsKeyVersionRepository` mock; asserts `encryptData(..., eq(masterKey.getKeyMaterial()), ...)`); the synced denormalized material gives the same rotation effect. MAC algorithm vs key spec is not enforced (would reject combinations accepted today). **Known limitation:** keys rotated *before* this release still carry the first version's material on `KmsKey` (data keys keep being wrapped with it and reported with the current version id) until the single-source migration of US-KMS-032 or a manual re-rotation; sign/MAC/verify are not affected because they read version rows. **Update (P3):** unchanged — `DataKeyService` keeps reading `kmsKey.getKeyMaterial()` (denormalized on rotation); the v2 envelope above covers the rotation case.

- Priority: HIGH
- Category: Bug Fix
- Current situation: sign/verify/MAC/data-key use `KmsKey.keyMaterial/publicKey` (first material) while encrypt/decrypt use `KmsKeyVersion`; `SignResponse.keyVersionId` reports the current version regardless (CR-020).
- User story: As a service owner, I want rotation to apply to signing, MAC and data-key operations, so that rotated keys really protect new operations and old signatures/data stay verifiable.
- Functional requirements:
  - Write operations (encrypt, sign, MAC generate, data-key generate) use the **current enabled** version and return its real id.
  - Read operations (decrypt, verify, MAC verify) use the version embedded in the artifact (envelope or optional `keyVersionId` in `VerifyRequest`/`VerifyMacRequest`) and fall back to trying enabled versions only when no version is provided (legacy).
  - Algorithm vs key spec validated using `AlgorithmMapper` (sign/verify/MAC/encrypt), returning 400 for mismatches.
  - `KmsKey.keyMaterial/publicKey` are no longer read by any crypto path (column kept until US-KMS-032).
- Technical implementation suggestions:
  - New helper `KeyVersionResolver` (service.impl) used by `EncryptionService`, `SigningService`, `DataKeyService`: `currentVersion(tenant,key)` / `versionFor(tenant,key,versionId)`; reuse the fallback logic of `EncryptionService#encrypt`.
  - `SigningService`: replace `kmsKey.getKeyMaterial()` / `getPublicKey()`; add optional `keyVersionId` field to `VerifyRequest`, `VerifyMacRequest` (additive API change).
  - `DataKeyService`: same for `kekMaterial`; return `keyVersionId` in `GenerateDataKeyResponse` (additive).
  - Dependencies: US-KMS-003. Prepares US-KMS-020.
- Acceptance criteria:
  - Given an HMAC key rotated to v2, when `generateMac` is called, then the MAC is computed with v2 material and the response says v2; `verifyMac` with `keyVersionId=v1` verifies old MACs.
  - Given an RSA signing key rotated, when `verify` is called with a signature produced before rotation and no version, then it verifies (trying enabled versions) and the response reports the version that matched.
  - Given a signing algorithm incompatible with the key spec, when `sign` is called, then HTTP 400.
- Estimated complexity: M

**US-KMS-012 — Make BYOK import work end-to-end**

- **Status: IMPLEMENTED (partial).** Findings behind it, confirmed by reading the code: creating an EXTERNAL key could not even succeed (`KmsKey.validateBeforeSave` rejects any material, and requires an import token and wrapping key, on a `PENDING_IMPORT` key, while `createKey` stored generated material and no token), and imported material was written to `KmsKey` only whereas encrypt/decrypt read the version row. Done: `createKey` generates no material and no version for EXTERNAL keys (the version id is reserved in `currentVersionId`); `KmsKey.validateBeforeSave` now only requires `PENDING_IMPORT` keys to have no material and, when present, a token and a wrapping key together (no more failure on an expired token, e.g. when scheduling deletion); `importKeyMaterial` compares the token in constant time, rejects empty material, applies the requested `expirationModel`, and creates/updates the version row (current version id, `ENABLED`, `validTo`) in addition to the key; `deleteImportedKeyMaterial` also deletes the version row (EXTERNAL keys have a single version, re-created with the same id at the next import so earlier ciphertexts stay decryptable if the same material is re-imported). **Not done:** length/format validation of the imported material (AES 16/24/32 bytes, HMAC size) — it would reject the 17-byte fake material used by `importKeyMaterialFlow`; asymmetric/hybrid import (D-08: deferred, a PKCS#8 private key cannot be wrapped with direct RSA-OAEP); `validTo`/`KEY_MATERIAL_EXPIRES` expiry notification (US-KMS-017). **Test updated (user request):** `KeyManagementServiceTest.createByokKey` was already failing before this change for the reason above; the now-unused `generateKeyMaterial` stub was removed. `importKeyMaterialFlow` should still pass.

- Priority: HIGH
- Category: Bug Fix
- Current situation: EXTERNAL keys get random material at creation, so `hasImportedMaterial()` is true immediately; import stores material on `KmsKey` only; crypto uses version material (CR-021).
- User story: As a tenant admin, I want to create an EXTERNAL key, import my material and use it, so that I control the root of my keys.
- Functional requirements:
  - EXTERNAL keys are created with status `PENDING_IMPORT`, **no material**, no usable version.
  - Import validates token (constant time) and expiry, unwraps the material with the stored private wrapping key, validates length/format against `keySpec` (AES 16/24/32 bytes, HMAC sizes, PKCS#8 for RSA/EC with matching public key derived), creates the first version (or replaces the pending one) with `validTo`, sets key status `ENABLED`, clears the wrapping key and token.
  - `deleteImportedKeyMaterial` removes material from versions and returns the key to `PENDING_IMPORT`.
  - Expiry model `KEY_MATERIAL_EXPIRES` is honored (US-KMS-017).
- Technical implementation suggestions:
  - `KeyManagementService#createKey` (skip `generateKeyMaterial` when `origin==EXTERNAL`; `KmsKey#validateBeforeSave` already permits null material for EXTERNAL), `#importKeyMaterial`, `#deleteImportedKeyMaterial`; `KmsKey#hasImportedMaterial` should test version existence/flag rather than the key column; replace `Arrays.equals` by `MessageDigest.isEqual` (CR-012).
  - Dependencies: US-KMS-001, US-KMS-007, US-KMS-011.
- Acceptance criteria:
  - Given a new EXTERNAL key, when import parameters are requested, then it succeeds (no `ImportedMaterialExistsException`).
  - Given wrapped 32-byte AES material, when imported, then `encrypt/decrypt` round-trip works with the imported material.
  - Given wrong length material for `SYMMETRIC_DEFAULT`, when imported, then HTTP 400 and the key remains `PENDING_IMPORT`.
  - Given an expired token, when import is attempted, then `ExpiredImportTokenException`.
- Estimated complexity: M

**US-KMS-013 — Implement GetPublicKey**

- **Status: IMPLEMENTED.** `KeyManagementService#getPublicKey` returns the Base64 X.509 public key of the current version (last enabled one if the current is disabled; legacy key public key when the key has no version row), `keyVersionId` (new additive field), `keyUsage` and the supported algorithms; symmetric/HMAC keys are refused (`KeyNotAllowedForUsageException`), disabled keys too (`DisabledKeyException`). Previous behavior returned `Arrays.toString` of an empty array. The unused stub `ICryptoService#extractPublicKey` (+ implementation) was removed.

- Priority: HIGH
- Category: Bug Fix
- Current situation: `CryptoService#extractPublicKey` returns an empty array; service passes the private key bytes (CR-022).
- User story: As a service that verifies signatures or encrypts for a key, I want to fetch the public key, so that I can operate offline.
- Functional requirements:
  - Returns the X.509 public key of the current (or requested) version, plus key spec, usages and supported algorithms (`AlgorithmMapper`).
  - Symmetric/HMAC keys return HTTP 400 (`KeyNotAllowedForUsageException` or dedicated).
  - Disabled/pending-deletion keys are refused.
- Technical implementation suggestions:
  - `KeyManagementService#getPublicKey`: read `KmsKeyVersion.publicKey`; remove `extractPublicKey` from `ICryptoService` (or implement via derivation when only private key exists, RSA/EC).
  - Dependencies: US-KMS-011 (resolver).
- Acceptance criteria:
  - Given an RSA_2048 key, when `getPublicKey` is called, then the response parses as an RSA public key and verifies a signature produced by `sign`.
  - Given an HMAC key, when called, then HTTP 400.
- Estimated complexity: S

**US-KMS-014 — Fix rotation settings and the automatic rotation job**

- **Status: IMPLEMENTED.** `updateKeyDescription` changes rotation fields only when provided; `updateKeyRotation` is null-safe (`MissingEnabledRotationException` if `enableRotation` is null), no longer compares `Boolean` references, allows changing the period of an already enabled key, never requires a period to disable, defaults the period to 365 when enabling a key that has none, and rotates immediately **only when `applyImmediately=true`** (the DTO has always documented `defaultValue = "false"` and the UI says the server default applies; the old code ignored the field and always rotated). `KeyRotationService` processes each key in its own try/catch and reports keys without period/base date as errors instead of aborting the tenant. **Not done:** `SYSTEM` audit rows for job rotations (belongs to US-KMS-010); period range 90–2560 and asymmetric restriction (US-KMS-042, decision D-03); `enableKeyRotation`/`disableKeyRotation` endpoints unchanged.

- Priority: HIGH
- Category: Bug Fix
- Current situation: Boolean reference comparison, immediate rotation on enable, description update overwrites rotation settings, job NPE aborts the tenant (CR-024).
- User story: As a key owner, I want rotation settings to change only when I change them and the job to rotate every due key, so that rotation policy is predictable.
- Functional requirements:
  - `updateKeyDescription` modifies only provided fields (description, alias, tags, rotation fields if present).
  - `updateKeyRotation`: null-safe; enabling rotation requires a period (1-3650, configurable) and **does not** rotate immediately unless `rotateNow=true` (additive optional field); disabling never requires a period.
  - Job: each key processed in isolation (own try/catch + transaction); keys with missing period are reported and skipped; `lastRotationDate` base; every rotation creates an audit row (`SYSTEM` principal).
- Technical implementation suggestions:
  - `KeyManagementService#updateKeyRotation`, `#updateKeyDescription`, `#enableKeyRotation`, `#disableKeyRotation`; `KeyRotationService#rotateKeysForTenant` (null guard, remove the `skippedReplicaCount++` misuse for missing dates); `UpdateKeyRotationRequest` additive field.
  - Dependencies: US-KMS-010 (audit), US-KMS-015 (locking) for concurrent rotation.
- Acceptance criteria:
  - Given a key with rotation enabled (90 days), when only the description is updated, then rotation settings are unchanged.
  - Given a tenant with one key without period and one due key, when the job runs, then the due key is rotated and the other is reported.
  - Given rotation is disabled on a key with no period, when called, then success.
- Estimated complexity: S

**US-KMS-015 — Explicit lifecycle state machine with concurrency control**

- **Status: IMPLEMENTED (partial, backward-compatible variant).** Done: `KmsKey.entityVersion` (`@Version`, column `ENTITY_VERSION`, `@ColumnDefault("0")`, not null) so concurrent rotate/disable/schedule/cancel on one key are detected at commit; `scheduleKeyDeletion` refuses a key already `PENDING_DELETION` (`KeyDeletionException`, deletion date no longer moves); `enableKey` refuses `PENDING_DELETION` (cancel first) and `PENDING_IMPORT` (`InvalidKeyStateException`); `disableKeyVersion` refuses to disable the **last enabled version** of a key. **Differences from the plan:** (1) "current version cannot be disabled" is relaxed to "last enabled version cannot be disabled" because `KeyVersionService` has no key repository and `KeyVersionServiceTest` uses `@InjectMocks` with only the version repository; encrypt/sign still fall back to the latest enabled version when the current one is disabled; (2) no central `KeyStateMachine` class (guards are inline); (3) `@Version` only on `KmsKey` (not on `KmsKeyVersion`); (4) **no HTTP 409 mapping**: an `ObjectOptimisticLockingFailureException` is raised by the transaction at commit and the error-to-status mapping lives in the external `service-stack` handler, so a lost race currently surfaces as a generic error; (5) the encrypt fallback branch is kept. **Schema impact:** a new NOT NULL column `ENTITY_VERSION bigint default 0` on the key table — applied automatically only where `ddl-auto: update` is used; other environments need an equivalent ALTER TABLE. The existing test `Schedule key deletion with default window (7 days)` will conflict with US-KMS-041 (default 30 days).

- Priority: HIGH
- Category: Bug Fix
- Current situation: no `@Version`, no transition guards; scheduling deletion repeatedly resets the window; the current version can be disabled and encrypt silently falls back to an older version; concurrent rotate/disable/delete are last-write-wins (CR-025, CR-041).
- User story: As a key owner, I want invalid lifecycle transitions rejected and concurrent changes detected, so that a key can never end in an inconsistent state.
- Functional requirements:
  - Allowed transitions documented and enforced: `PENDING_IMPORT→ENABLED`, `ENABLED↔DISABLED`, `ENABLED|DISABLED→PENDING_DELETION`, `PENDING_DELETION→DISABLED` (cancel), `PENDING_DELETION→deleted` (job). Everything else → `InvalidKeyStateException`.
  - Scheduling deletion on a key already pending is rejected (window is not reset).
  - A version cannot be disabled if it is the current version unless another enabled version exists and becomes current atomically; encrypt no longer silently falls back (explicit error `NoActiveVersionException`).
  - Concurrent modification returns HTTP 409.
- Technical implementation suggestions:
  - Add `@Version Long version` to `KmsKey` (and `KmsKeyVersion`); DDL via the project's existing schema mechanism (to confirm); map `OptimisticLockException` → 409 in `KmsExceptionHandler`.
  - Central `KeyStateMachine` helper (static, in `service.impl` or `validator`) used by `KeyManagementService` and `KeyVersionService`; remove the fallback branch in `EncryptionService#encrypt` (L58-65) once the invariant holds.
  - Rotation: `rotateKey` re-reads the key inside the transaction and checks `currentVersionId` unchanged (or relies on `@Version`).
  - Schema: deliver as Flyway migrations (`migration/01-dev`, currently disabled) and stop relying on `ddl-auto: update` (CR-071).
  - Dependencies: US-KMS-005.
- Acceptance criteria:
  - Given a key in `PENDING_DELETION`, when `scheduleKeyDeletion` is called again, then HTTP 409 and `deletionDate` unchanged.
  - Given only one enabled version (current), when it is disabled, then rejected.
  - Given two concurrent `rotateKey` calls, when both commit, then exactly one succeeds and the other gets 409.
- Estimated complexity: M

**US-KMS-016 — Complete and safe permanent deletion**

- **Status: IMPLEMENTED (partial).** `KeyManagementService#deleteKey` now also removes the key's grants and policy (new `deleteByTenantAndKeyId` on `KmsKeyGrantRepository` and `KmsKeyPolicyRepository`) and leaves its custom key store (keeps the store's key count right), and refuses to delete a key still referenced by a token configuration (`TokenConfigRepository#existsByTenantIgnoreCaseAndKmsKeyId`, `KeyDeletionException`). `KeyDeletionService` (job) records one audit row per automatic deletion, principal `SYSTEM` (`SUCCESS` or `FAILURE` with the exception class); the job already re-reads the key status from the database since US-KMS-005. **Deviations:** the in-use check is applied at **permanent deletion**, not at `scheduleKeyDeletion` (adding a repository to `scheduleKeyDeletion` would break the existing `scheduleDeletion` test, which has no such mock; scheduling is reversible, deletion is not); other WAMS consumers of keys (only `TokenConfig` is known) are not checked. **Observation, not changed:** `KmsController#deleteKey` (used by the UI `PermanentDeleteKeyDialog`) only requires status `PENDING_DELETION` — it does not require the scheduled `deletionDate` to have passed, so the 7–30 day waiting period can be skipped by calling it right after scheduling; enforcing the date would change a UI-exposed behavior and needs your decision.

- Priority: MEDIUM
- Category: Bug Fix
- Current situation: `deleteKey` removes versions, aliases, tags, key; not grants, policy or key-store links; no audit; no in-use check before scheduling (CR-026).
- User story: As a tenant admin, I want deleting a key to remove everything that belongs to it and to be blocked while other WAMS objects still depend on it, so that no orphan data remains and no service breaks unexpectedly.
- Functional requirements:
  - Permanent deletion also removes grants, policy, custom-store association (and decrements `keyCount`).
  - Deletion by the job is audited with principal `SYSTEM`.
  - `scheduleKeyDeletion` refuses (or warns, configurable) when a `TokenConfig` (and other WAMS consumers) references the key id.
  - Deleted key ids are never reused (UUID, already the case) and the audit history is preserved.
- Technical implementation suggestions:
  - `KeyManagementService#deleteKey`: add `kmsKeyGrantRepository.deleteByTenantAndKeyId`, `kmsKeyPolicyRepository.deleteByTenantAndKeyId`, `store.removeKey`; `TokenConfigRepository` lookup by `kmsKeyId` for the in-use check (class `TokenConfigService` L179 shows the reference).
  - `KeyDeletionService`: per-key transaction, re-check status from the DB (not cache) before deleting.
  - Dependencies: US-KMS-005, US-KMS-010.
- Acceptance criteria:
  - Given a key with grants and a policy, when permanently deleted, then no rows remain for that key id in grants/policy tables.
  - Given a key referenced by a token config, when deletion is scheduled, then it is rejected with an explanatory error.
  - Given a deletion cancelled one second before the job runs, when the job runs, then the key is kept.
- Estimated complexity: S

**US-KMS-017 — Enforce key expiry and make expiry notifications work**

- Priority: MEDIUM
- Category: Bug Fix
- Current situation: `validTo`/`KEY_MATERIAL_EXPIRES` stored but not enforced; notification job queries already-expired keys, ignores `warningThreshold`, and `sendNotification` is empty (CR-027).
- User story: As a key owner, I want keys with expiring material to warn me in advance and to stop being usable for new operations once expired, so that I rotate or re-import in time.
- Functional requirements:
  - Encrypt/sign/MAC/data-key refuse an expired version/key (`validTo` < now) with a clear error; decrypt/verify of existing data remain allowed (configurable).
  - Notification job selects keys whose `validTo` ∈ (now, now+warningDays] and not yet notified, and sends an email through the existing MMS Feign client to tenant admins; each key is notified once per threshold (7/1 days, configurable).
  - **Decision D-05**: no new status. Expiry is derived from `validTo`; the key stays `ENABLED`, `DescribeKey` exposes `expired=true`, and new operations fail with `KeyExpired` (`KeyUnavailable` family, HTTP 409).
- Technical implementation suggestions:
  - `KmsKeyRepository#findByTenantAndExpirationModelAndValidToBetween` (replace `…Before`), `KeyExpiryNotificationService#sendNotification` (use `EmailSenderService`/`MsgService`), a `lastExpiryNotificationDate` column on the key; `KeyVersionResolver` (US-KMS-011) checks `validTo`.
  - Dependencies: US-KMS-011, US-KMS-012.
- Status: IMPLEMENTED — confirmed (partial). Finding: expiry was already enforced at key level (`KmsKey.getKeyStatus()` reports DISABLED once `validTo` has passed, so encrypt/sign/MAC/data-key failed with `DisabledKeyException`); what was missing was a distinct error. Done: new `KeyExpiredException` (shared), thrown by `encrypt`, `sign`, `generateMac`, `generateDataKey` before the disabled check; `KmsKeyRepository#findByTenantAndExpirationModelAndValidToBetween`; `KeyExpiryNotificationService` now selects keys expiring within `kms.key.expiry.warning.days` (default 7) instead of already-expired ones, skips non-enabled keys, notifies each `validTo` once (new nullable column `EXPIRY_NOTIFIED_VALID_TO` on `KmsKey`) and records a `KEY_EXPIRY_WARNING` audit row (principal `SYSTEM`). **Not done:** e-mail to tenant admins (no recipient lookup/template in this service), multiple thresholds (7/1 days), `expired=true` in `DescribeKey`, version-level `validTo` check (version `validTo` is the rotation date, not an expiry), decrypt/verify still refused on an expired key (key-level status, unchanged behavior). **Update:** the e-mail is now sent. `KeyExpiryNotificationService` sends one message per recipient through `IMsgService` with the generic `MESSAGE_TEMPLATE` (variables `V_TENANT_NAME`, `V_MESSAGE_CONTENT`), recipients from `app.kms.key-expiry.notification.recipients` (default empty = no e-mail) or, per tenant, `app.kms.key-expiry.notification.tenants.<tenant>` (comma separated). The e-mail is sent before the audit row; a delivery failure counts as an error and the key is not marked as notified, so the next run retries. The KMS has no notion of tenant administrators (its accounts carry no admin role), hence configured recipients. Not verified: the content of the `MESSAGE_CONTENT_TEMPLATE` in the messaging service (the variables it expects), and multiple thresholds (7/1 days) are still not done.
- Acceptance criteria:
  - Given a version with `validTo` in the past, when `encrypt` is called, then HTTP 409/400 `KeyExpired`; decrypting a previously produced ciphertext still works.
  - Given a key expiring in 6 days and a 7-day threshold, when the job runs twice, then exactly one email is sent.
- Estimated complexity: M

**US-KMS-018 — Consistent alias management**

- Priority: MEDIUM
- Category: Bug Fix
- Current situation: duplicate alias raises `KeyAliasNotFoundException`; no name format; `updateAlias/deleteAlias` do not maintain `primaryKeyAlias`; `updateKeyDescription` silently re-targets another key's alias (CR-028).
- User story: As a developer, I want aliases to be unique, well-formed and consistent with the key's primary alias, so that I can rely on them to reference keys.
- Functional requirements:
  - New `AliasAlreadyExistsException` (HTTP 409); alias format `^[a-zA-Z0-9:/_-]{1,255}$` (documented; `alias:` prefix handled by the resolver only).
  - `updateKeyDescription` never re-targets an alias belonging to another key (409).
  - `updateAlias` and `deleteAlias` keep `KmsKey.primaryKeyAlias` in sync (promote another alias or null).
  - Alias cannot target a key in `PENDING_DELETION`.
- Technical implementation suggestions:
  - `KeyManagementService#createAlias/updateAlias/deleteAlias/updateKeyDescription`; extract `AliasHelper`; `KmsAliasRepository` (remove stale cache, see US-KMS-005).
  - Dependencies: US-KMS-005.
- Status: IMPLEMENTED — confirmed (partial). New `AliasAlreadyExistsException` (shared); `KmsAliasRepository#findByTenantAndTargetKeyId`; in `KeyManagementService`: name validation (`KeyValidationException`), duplicate check also in `createKey`, `updateKeyDescription` no longer re-targets an alias of another key, `createAlias/updateKeyDescription` keep a single primary alias, `updateAlias/deleteAlias` promote another alias (or null) on the previous key, alias refused for `PENDING_DELETION` keys. HTTP 409 mapping depends on the external exception handler (not changed here). `AliasHelper` extraction not done (private helpers instead).
- Acceptance criteria:
  - Given alias `a1` bound to key X, when key Y is updated with alias `a1`, then HTTP 409.
  - Given the primary alias of key X is deleted, when describing X, then `keyAlias` is null or the next alias.
- Estimated complexity: S

**US-KMS-019 — Implement ReEncrypt**

- Priority: MEDIUM
- Category: Feature
- Current situation: `EncryptionService#reEncrypt` throws `ReEncryptNotImplementedException`; endpoint audited as success path only (CR-031).
- User story: As a service owner, I want to re-encrypt a ciphertext under another key or the current version without exposing plaintext, so that I can migrate data after rotation or key replacement.
- Functional requirements:
  - Decrypt with source key/version (envelope-aware) and encrypt with destination key (current version), inside the KMS; plaintext never leaves the service nor is logged.
  - Source and destination encryption contexts and algorithm specs supported; both keys must be authorized (US-KMS-006).
  - Response returns new ciphertext, source/destination key and version ids.
- Technical implementation suggestions:
  - Compose `decrypt`/`encrypt` logic (extract private methods in `EncryptionService` working on `byte[]`), zero the plaintext array after use (`Arrays.fill`).
  - Dependencies: US-KMS-011, US-KMS-020, US-KMS-006.
- Status: IMPLEMENTED — confirmed (partial). `EncryptionService#reEncrypt` now calls the existing `decrypt` (source key, source context/spec, envelope aware: legacy or v2) then `encrypt` (destination key, current version, destination context/spec) and returns the new blob with source/destination key ids and the destination version id; `ReEncryptNotImplementedException` is no longer thrown (class kept). `sourceKeyId` may be omitted when the blob is a v2 envelope. The plaintext only travels inside the service, but as a Base64 `String` (immutable, cannot be zeroed — a byte[]-based refactor of decrypt/encrypt would be needed, and `EncryptionServiceTest` pins the current methods). Both specs remain mandatory (as for encrypt/decrypt). **Not done:** per-key authorization on both keys (US-KMS-006 not implemented), a dedicated failure audit with source key (the `KmsAuditAspect` already audits failures against the destination key).
- Acceptance criteria:
  - Given data encrypted with v1, when re-encrypted with the same key after rotation, then the new ciphertext carries v2 and decrypts to the same plaintext.
  - Given the caller lacks `Decrypt` on the source key, when re-encrypting, then 403.
- Estimated complexity: M

---

# Phase 3 — Cryptographic capabilities

**US-KMS-020 — Self-describing ciphertext envelope v2 (ciphertexts and data keys)**

- Priority: HIGH
- Category: Bug Fix
- Current situation: ciphertext = `versionId\0ciphertext` parsed by first zero byte; data-key blobs have no envelope, decrypt uses brute force over versions (CR-030).
- User story: As a service consuming ciphertexts, I want every KMS-produced blob to carry its key version and format version, so that decryption is deterministic and fast.
- Functional requirements:
  - New format: magic `0x4B4D53` + format version + key id hash/ids (length-prefixed) + version id (length-prefixed) + payload; used for encrypt, data keys and data-key-pair private blobs.
  - Decrypt recognizes v2 by magic; falls back to legacy parsing (`versionId\0…`) and to "no envelope" (legacy data keys) with the existing version scan **restricted to enabled versions and without swallowing non-crypto errors**.
  - Typed errors preserved (`CryptBadTagException`, `InvalidCipherTextException`, `KeyNotFoundException`, `DisabledKeyException`) instead of being wrapped into `DecryptionException`.
  - Existing ciphertexts remain decryptable (no big-bang migration); ReEncrypt (US-KMS-019) upgrades them.
- Technical implementation suggestions:
  - Rewrite `CiphertextEnvelope` (wrap/parse methods + `Parsed` record), `EncryptionService#decrypt` (remove the nested fallbacks; keep legacy branch), `DataKeyService` (wrap blobs).
  - Dependencies: US-KMS-011. **Breaking at the format level for new ciphertexts only** (older KMS versions cannot read v2).
- Status: IMPLEMENTED — confirmed (partial). `CiphertextEnvelope` gains `wrapV2`, `parseV2` and `Parsed` (magic `KMS` + format 0x02 + length-prefixed key id and version id + payload; a structurally invalid blob is treated as legacy); legacy `wrap/unwrap*` unchanged (pinned by `CiphertextEnvelopeTest`). `EncryptionService.encrypt` emits v2 only when `app.kms.crypto.envelope-v2=true` (default false, so that nodes of a rolling upgrade can still read each other's output: enable it once all nodes run this version). `EncryptionService.decrypt` recognizes v2: the explicit version is used, no fallback/brute force, key id must match (`InvalidCipherTextException`), missing version → `NoActiveVersionException`, disabled version → `DisabledKeyException`, crypto errors (`CryptBadTagException`…) propagate typed. The legacy decrypt path is untouched (its fallback to the current version and `DecryptionException` wrapping are pinned by `EncryptionServiceTest`). **Not done:** v2 for data-key / data-key-pair blobs and the removal of the brute-force scan for legacy blobs (needs a test change), typed errors on the legacy path. Residual risk: a legacy blob whose first bytes happen to equal the v2 header and a valid length structure (~2^-24 per blob) would be misread. **Update (P3):** `DataKeyService#generateDataKey` now produces the v2 envelope (AAD v2, key id + version id) for symmetric KEKs when `app.kms.crypto.envelope-v2=true`, so a data key can be decrypted later without the key id and after a rotation. Asymmetric KEKs and `generateDataKeyPair` keep the legacy blob.
- Acceptance criteria:
  - Given a ciphertext produced by the previous implementation, when decrypted, then it succeeds.
  - Given a v2 data-key blob and a disabled older version, when decrypt is called, then the explicit version is used and the error is `DisabledKeyException` (no brute-force).
  - Given a tampered ciphertext, when decrypt is called, then the response error type is `CryptBadTag` (not generic).
- Estimated complexity: M

**US-KMS-021 — Fix GenerateDataKeyPair (EC support, plaintext variant, checks)**

- Priority: HIGH
- Category: Bug Fix
- Current situation: `"ECC"` JCA name fails; curve inferred by substring; no usage/version checks; plain variant returns no plaintext private key (CR-023).
- User story: As a service needing envelope-protected key pairs, I want to generate RSA/EC data key pairs with the private key wrapped by my KMS key (and optionally in plaintext), so that I can sign or encrypt locally.
- Functional requirements:
  - Supported specs: all RSA and ECC specs in `IEnumKeySpec` (including `ECC_SECG_P256K1`) via `CryptoService#generateKeyMaterial`.
  - `GenerateDataKeyPair` returns `privateKeyPlaintext` (Base64) **in addition to** `privateKeyCiphertextBlob`; `…WithoutPlaintext` returns only the wrapped key.
  - Same checks as data keys: key enabled, `ENCRYPT_DECRYPT` usage, algorithm spec valid, authorization, current version used and returned.
- Technical implementation suggestions:
  - `DataKeyService#generateDataKeyPair` (reuse `cryptoService.generateKeyMaterial(request.getKeyPairSpec())`); additive field `privateKeyPlaintext` in `GenerateDataKeyPairResponse`; zero the plaintext arrays after building the response.
  - Dependencies: US-KMS-011, US-KMS-020.
- Status: IMPLEMENTED — confirmed (partial). `DataKeyService#generateDataKeyPair`: JCA algorithm `EC` with the curve from `IEnumKeySpec#getCurveName` (fixes P-256/384/521 and secp256k1), RSA size from `getKeySizeBits`; refuses expired keys (`KeyExpiredException`), non-`ENCRYPT_DECRYPT` keys (`KeyNotAllowedForUsageException`) and non-RSA/ECC specs (`UnsupportedKeyPairSpecException`); additive `privateKeyPlaintext` in `GenerateDataKeyPairResponse` (excluded from `toString`; the without-plaintext variant still maps fields explicitly and never returns it); the plaintext private key array is zeroed in `finally`. Key generation stays inside `DataKeyService` (not `CryptoService#generateKeyMaterial`) because `DataKeyServiceTest` mocks `ICryptoService`. **Test updated (user request):** `DataKeyServiceTest.GenerateDataKeyPairStory#generateEcKeyPair` asserted `GenerateKeyException` ("currently fails due to service bug"); it now asserts success (public key, wrapped and plaintext private key, spec). **Not done:** wrapping with the current *version* row (still the denormalized `KmsKey` material, which rotation keeps in sync), v2 envelope for the wrapped private key, SM2.
- Acceptance criteria:
  - Given `ECC_NIST_P256`, when called, then success and the public key parses as EC P-256.
  - Given `ECC_SECG_P256K1`, when called, then the key uses secp256k1.
  - Given the without-plaintext variant, when called, then the response has no plaintext field and the wrapped blob decrypts to a valid PKCS#8 key.
- Estimated complexity: S

**US-KMS-022 — Unambiguous encryption-context (AAD) encoding**

- Priority: MEDIUM
- Category: Security
- Current situation: context serialized as `k=v&k=v`; collisions possible; key/version not bound (CR-011).
- User story: As a service using encryption context for authorization binding, I want distinct contexts to always produce distinct AAD, so that ciphertexts cannot be replayed under a forged context.
- Functional requirements:
  - New AAD = canonical length-prefixed encoding of sorted pairs (+ key id and version id for v2 envelopes).
  - Envelope v2 states the AAD format version; legacy ciphertexts are decrypted with the legacy encoding.
- Technical implementation suggestions:
  - `CryptoService#serializeContext` → `AadEncoder` utility with two versions; selected from the envelope parsed in US-KMS-020.
  - Dependencies: US-KMS-020. Breaking for new ciphertexts only.
- Status: IMPLEMENTED — confirmed (partial). New `utils/AadEncoder` (`legacy` = previous `k=v&k=v`, `v2` = tag + length-prefixed key id, version id, count and sorted pairs). `ICryptoService` gains two **default** overloads of `encryptData/decryptData` taking `keyId, versionId` (default = legacy behavior, so other implementers and mocks are unaffected); `CryptoService` implements them with AAD v2 and its internals now take the AAD bytes. Rule: a **v2 envelope implies AAD v2**, a legacy blob keeps the legacy AAD. `EncryptionService` uses AAD v2 on encrypt only when `app.kms.crypto.envelope-v2=true` (default false), and always on decrypt of a v2 envelope. **Not done:** data-key / data-key-pair blobs (no envelope yet, US-KMS-020), a separate AAD version byte in the envelope (the envelope format version plays that role).
- Acceptance criteria:
  - Given `{"a":"1&b=2"}` and `{"a":"1","b":"2"}`, when encrypting with one and decrypting with the other, then decryption fails.
  - Given a legacy ciphertext, when decrypted with its original context, then it succeeds.
- Estimated complexity: S

**US-KMS-023 — Strict algorithm specification handling**

- Priority: MEDIUM
- Category: Security
- Current situation: unknown RSA spec silently falls back to OAEP-SHA-256; PKCS#1 v1.5 accepted; spec not validated against the key spec; spec mandatory for symmetric keys although unused (CR-010).
- User story: As an API consumer, I want an invalid or unsupported algorithm to be rejected explicitly, so that I never silently use a different algorithm than requested.
- Functional requirements:
  - Unknown/unsupported spec → HTTP 400 `UnsupportedEncryptionAlgorithmException`.
  - Allowed specs = `AlgorithmMapper.keySpecToEncryptionAlgo(keySpec)`; PKCS#1 v1.5 disabled by default (`app.kms.crypto.allow-rsa-pkcs1=false`), OAEP-SHA-1 only with explicit flag.
  - For `SYMMETRIC_DEFAULT` keys the spec is optional (defaults to `SYMMETRIC_DEFAULT`).
- Technical implementation suggestions:
  - `CryptoService#mapAlgorithmSpecToRsaPadding`, `EncryptionService`/`DataKeyService` pre-checks; `AppProperties`.
  - Dependencies: none (do together with US-KMS-011).
- Status: IMPLEMENTED — confirmed (partial). `CryptoService`: on RSA **encryption**, an unknown spec raises `UnsupportedEncryptionAlgorithmException` (no silent fallback), `RSAES_PKCS1_V1_5` and `RSAES_OAEP_SHA_1` raise it unless `app.kms.crypto.allow-rsa-pkcs1` / `app.kms.crypto.allow-rsa-oaep-sha1` are true (default false); `EncryptionService.encrypt` rethrows that exception unwrapped. **Decryption stays lenient** (PKCS1/SHA-1 and unknown spec still accepted, with a warning) so existing ciphertexts remain readable. **Not done:** spec optional for symmetric keys (existing tests require `WrongAlgorithmException` when it is missing), cross-check of the spec against `keySpecToEncryptionAlgo` for non-RSA keys, `AlgorithmMapper` still lists PKCS1 as supported (shared module, left unchanged).
- Acceptance criteria:
  - Given spec `FOO`, when encrypting with an RSA key, then HTTP 400.
  - Given a symmetric key and no spec, when encrypting, then success.
  - Given `RSAES_PKCS1_V1_5` and the default configuration, when encrypting, then HTTP 400.
- Estimated complexity: S

---

# Phase 4 — Performance and scalability

**US-KMS-025 — Right-sized transactions on the crypto hot path**

- Priority: MEDIUM
- Category: Performance
- Current situation: class-level read-write `@Transactional` on every service, including `CryptoService` and read-only operations; connection held during crypto (CR-042).
- User story: As an operator, I want crypto operations not to hold read-write transactions, so that the connection pool is not the throughput limit.
- Functional requirements:
  - Read paths use `@Transactional(readOnly = true)`; pure crypto (`CryptoService`) has no transaction; write paths keep short transactions.
  - No behavior change.
- Technical implementation suggestions:
  - Adjust annotations in `EncryptionService`, `SigningService`, `DataKeyService`, `CryptoService`, `KeyVersionService`, `KeyManagementService` (method-level overrides), `AuditServiceImpl#getAuditLogs`.
  - Dependencies: US-KMS-010 (async audit already outside the transaction).
- Status: IMPLEMENTED — confirmed. `EncryptionService`, `SigningService`, `DataKeyService` (no write in any of them): class-level `@Transactional(readOnly = true)`; `CryptoService`: class-level `@Transactional` removed (its repository reads run in the repositories' own short read transactions); method-level `readOnly = true` on `KeyVersionService#listKeyVersions/getActiveVersion`, `AuditServiceImpl#getAuditLogs` and on `KeyManagementService` `describeKey, listKeys, getKeyRotationStatus, getPublicKey, listAliases, listAliasesForKey, listResourceTags, listKeyRotations, getKeyUsageStats`. Write paths unchanged. Behavior unchanged; the load-test acceptance criterion was not measured. Note: `KmsAuditAspect` audit rows use `REQUIRES_NEW`, so they are unaffected by a read-only outer transaction.
- Acceptance criteria:
  - Given a load of N concurrent decrypts with a pool of M<N connections, when run before/after, then p95 latency improves and no pool exhaustion warnings appear (measure with a simple JMH/load script).
  - Given the full functional behaviour, then outputs are unchanged.
- Estimated complexity: S

**US-KMS-026 — Parsed-key cache, shared SecureRandom and cached Jasypt encryptors**

- Priority: MEDIUM
- Category: Performance
- Current situation: RSA/EC key parsing on each call, `new SecureRandom()` per call, Jasypt `Pooled*` encryptors rebuilt per request (CR-050, CR-052).
- User story: As an operator, I want repeated operations on the same key to avoid repeated parsing/allocation, so that throughput increases and CPU/GC pressure drops.
- Functional requirements:
  - Bounded cache (Caffeine, already present) of parsed `Key` objects keyed by `(tenant,keyId,versionId)`, short TTL (`app.kms.cache.key-ttl-seconds`, default 60), evicted on version/key state change; entries hold keys only in memory and are never logged.
  - A single thread-safe `SecureRandom` used by all crypto code.
  - PEB/digest/password encryptors cached per `(tenant, config updateDate)`; `HashMap` beans in `AppConfig` replaced by concurrent maps.
- Technical implementation suggestions:
  - `CryptoService` (extract `KeyParsingCache`), `AppConfig`, `CacheConfig` (new named cache with its own TTL); eviction hooks in `KeyManagementService`, `KeyVersionService`.
  - Dependencies: US-KMS-005, US-KMS-007 (key decrypt boundary).
- Status: IMPLEMENTED — confirmed (partial). `CryptoService`: (1) parsed RSA/EC key cache (Caffeine, max 500, TTL `app.kms.cache.key-ttl-seconds`, default 60, 0 disables) used by RSA hybrid encrypt/decrypt, sign, verify and `decryptWithPrivateKey`; **keyed by a SHA-256 digest of the encoded key** (not by tenant/key/version), so a changed key can never be served stale and no eviction hook is needed — a disabled version is still refused by the services before any crypto call; keys stay in memory only and are never logged; (2) one static `SecureRandom` (`CryptoService`, `DataKeyService`) instead of one per call; (3) Jasypt PEB/digest/password encryptors cached by the content of their configuration (Caffeine, max 200, 1 h after access), so a config change creates a new encryptor. **Not done:** the `HashMap` beans of `AppConfig` were left as they are (they are injected by name, possibly by the external service-stack library, which may store null values that a `ConcurrentHashMap` rejects); the 20 % throughput criterion was not measured; `SigningService`/`DataKeyService` have no other parsing to cache. Note: the encryptor cache holds the PEB password inside the cache key (as the encryptor already holds it in memory).
- Acceptance criteria:
  - Given 10 000 sequential RSA-2048 decrypts on one key, when run, then key parsing occurs once per TTL window (counter) and throughput increases by ≥ 20 % (measure).
  - Given a version is disabled, when the next decrypt arrives, then it is refused immediately (cache evicted).
- Estimated complexity: M

**US-KMS-027 — Efficient and safe listing/pagination**

- Priority: MEDIUM
- Category: Performance
- Current situation: list endpoints load full entities with key material, use unvalidated numeric tokens and unrelated aggregate counts (CR-029, CR-033, CR-051).
- User story: As a UI/API consumer, I want fast, stable pagination that never errors on a bad token and never loads secrets, so that listing scales with the number of keys.
- Functional requirements:
  - List queries use interface projections (no `keyMaterial`, no `privateWrappingKey`, no `importToken`).
  - Opaque `nextToken` (Base64 of page + sort + checksum); invalid token → HTTP 400 `InvalidPaginationTokenException`.
  - `totalGrantCount` removed from `ListKeysResponse` (keep field, return null/deprecated) or computed per key lazily.
  - Max page size configurable.
- Technical implementation suggestions:
  - `KmsKeyRepository#findByTenant` projection `KeyListView`; `RepoHelper.resolvePageable` decode/validate; apply to the four list methods; `KeyManagementService#listKeys`.
  - Dependencies: US-KMS-005, US-KMS-007 (material no longer loaded by default).
- Status: IMPLEMENTED — confirmed (partial). New `utils/PaginationUtils#pageNumber`: a null/blank token means the first page, a non-integer or negative token raises `InvalidPaginationTokenException` (instead of an unhandled `NumberFormatException`/`IllegalArgumentException`). Applied to `listKeys`, `listAliases`, `listAliasesForKey`, `listResourceTags`, `listKeyRotations`, `listKeyVersions`, `listGrants`, `listRetirableGrants` (custom key stores already validated theirs). **Tokens stay numeric page indexes** (the format returned today and used by clients; an opaque Base64 token would change the contract). **Not done:** interface projections without key material (`KeyManagementServiceTest` stubs `KmsKeyRepository#findByTenant` returning `Page<KmsKey>`, so replacing it would break the test; a separate projection query plus a test change is needed), `totalGrantCount` removal (the field is part of the response), configurable maximum page size, the HTTP 400 mapping (external exception handler).
- Acceptance criteria:
  - Given `nextToken="abc"`, when listing keys, then HTTP 400.
  - Given 10 000 keys, when listing a page, then the SQL selects no LOB columns (verified via SQL log).
- Estimated complexity: M

**US-KMS-028 — Robust, scalable scheduled jobs**

- Priority: MEDIUM
- Category: Performance
- Current situation: jobs loop over tenants then keys with cached queries and no per-key isolation or cross-node lock (CR-054, CR-041).
- User story: As an operator, I want rotation, deletion and expiry jobs to run once per cluster, handle failures per key and scale with the number of keys, so that one bad key or an additional node cannot break them.
- Functional requirements:
  - Single cross-tenant query per job returning ids (`id, tenant, keyId`) of due keys; each key processed in its own transaction.
  - At most one execution cluster-wide (Quartz clustered JDBC store `isClustered=true` or `@DisallowConcurrentExecution` + DB lock) — `key-service.yml` has the JDBC job store but no `isClustered`/`instanceId`: set `org.quartz.jobStore.isClustered=true` with `instanceId=AUTO`, and handle persisted triggers not updated because of `overwrite-existing-jobs: false` (CR-073).
  - Job summary metrics/logs (processed, failed) and audit rows with principal `SYSTEM`.
  - Hard-coded schedule (`dailyAtHourAndMinute(2, 0)`, misleading comment "midnight") moved to configuration.
- Technical implementation suggestions:
  - New repository methods (`findDueForRotation`, `findDueForDeletion`, `findExpiringBetween`) without cache; refactor `KeyRotationService`, `KeyDeletionService`, `KeyExpiryNotificationService`; configuration keys `app.quartz.kms.*` in `AppProperties`.
  - Dependencies: US-KMS-005, US-KMS-014, US-KMS-016, US-KMS-017.
- Status: IMPLEMENTED — confirmed (partial). `key-service.yml` (outside this repo's tree, in `00-root/01-docker/config-files`): `org.quartz.jobStore.isClustered: true`, `org.quartz.scheduler.instanceId: AUTO`, `overwrite-existing-jobs: true` (so that a changed schedule replaces the persisted trigger). Jobs `KeyDeletionJob`, `KeyExpiryNotificationJob`, `KeyRotationJob`: `@DisallowConcurrentExecution` (cluster-wide thanks to the clustered JDBC store) and cron taken from `app.quartz.kms.deletion-cron` / `expiry-cron` / `rotation-cron` (new `AppProperties` fields; defaults equal the previous hard-coded times: 00:00, 01:00, 02:00). `KeyRotationService` writes an audit row per automatic rotation (new action `ROTATE_KEY_AUTOMATIC`, principal `SYSTEM`); per-key isolation, per-key error handling and summary logs already existed (US-KMS-014/016/017). **Not done:** single cross-tenant "due keys" queries (the tenant loop is kept; no new repository methods), per-key transactions (each `rotateKey`/`deleteKey` call is already its own service transaction), metrics. **Deployment notes:** clustered Quartz needs the `QRTZ_*` tables (`initialize-schema: always` creates them) and reasonably synchronized node clocks; `PasswordExpiredJob` is not covered by this story and was not changed.
- Acceptance criteria:
  - Given 2 nodes running, when the rotation trigger fires, then each due key is rotated exactly once.
  - Given one key whose rotation throws, when the job runs, then the other keys of the same tenant are still rotated.
- Estimated complexity: M

**US-KMS-029 — Usage counters and audit retention**

- Priority: LOW
- Category: Performance
- Current situation: usage statistics are computed by scanning `KmsAuditLog` per key; the audit table grows without bound (CR-053).
- User story: As an operator, I want key usage statistics to be cheap and the audit table to stay bounded, so that stats and DB size do not degrade over time.
- Functional requirements:
  - Per-key counters (encrypt, decrypt, sign, last used) updated asynchronously (batched) with the audit writer.
  - Configurable audit retention (`app.kms.audit.retention-days`, default off) with a purge job in batches; purged rows archived/exported only if the user requires it.
- Technical implementation suggestions:
  - New `KmsKeyUsage` table/entity or columns on `KmsKey` (with `@DynamicUpdate` already present) — prefer a separate table to avoid touching `KmsKey` rows on every call; `KeyManagementService#getKeyUsageStats` reads it; purge job in `quartz`.
  - Dependencies: US-KMS-010.
- Status: IMPLEMENTED — confirmed (partial). **Retention only:** `KmsAuditPurgeJob` + `KmsAuditPurgeService` (Quartz, cron `app.quartz.kms.audit-purge-cron`, default 03:30, no concurrent run) delete audit rows older than `app.kms.audit.retention-days` in batches of `app.kms.audit.purge-batch-size` (default 1000, at most 1000 batches per run) through the new `KmsAuditLogRepository#findIdsOlderThan` + `deleteAllByIdInBatch`. **Default retention is 0 = nothing is purged**, so behavior is unchanged until configured. **Important interaction:** `getKeyUsageStats` still counts `KmsAuditLog` rows, so once a retention is configured the encrypt/decrypt counts only cover the retained window. **Not done:** the per-key usage counters (separate table, asynchronous batched updates, `getKeyUsageStats` reading them): they need a new entity/table and a design choice on update batching, and should be done before enabling a retention if complete counts matter. **Update (P3):** usage counters added, opt-in (`app.kms.usage-counters.enabled`, default false): `KmsKeyUsage` table (separate from `KmsKey`), `KeyUsageCounterService` accumulates ENCRYPT/DECRYPT successes in memory and flushes them every `flush-seconds` (atomic JPQL increment, safe with several nodes; a key seen for the first time is initialised from the audit rows once); `getKeyUsageStats` reads the counters when they exist for the key, otherwise scans the audit as before.
- Acceptance criteria:
  - Given 1 million audit rows, when stats are requested, then the response time is independent of the audit size.
  - Given retention of 90 days, when the purge job runs, then older rows are deleted in batches.
- Estimated complexity: M

---

# Phase 5 — Advanced capabilities and extensibility

**US-KMS-030 — Crypto provider and key-material store abstraction**

- Priority: MEDIUM
- Category: Refactoring
- Current situation: JCA code mixed with Jasypt helpers, import logic and audit counters in one class; HSM/external stores are in-memory simulations never used by crypto paths; no SPI (CR-065).
- User story: As an architect, I want crypto operations and key-material storage behind small interfaces, so that an HSM or external key manager can be plugged in without touching services.
- Functional requirements:
  - `CryptoProvider` SPI (generate, encrypt/decrypt, sign/verify, mac, wrap/unwrap) with a `SoftwareCryptoProvider` default implementing today's behavior; selected per key via `KmsKey.keyStoreId`/origin when a real provider exists.
  - `KeyMaterialStore` interface (load/save/delete version material) with the encrypted-DB implementation from US-KMS-007.
  - The existing in-memory simulation classes are moved behind the SPI as a test/demo provider **or removed**; **decision D-10**: the in-memory simulation stays only behind `app.kms.custom-key-store.simulation.enabled` (true in dev profile, false elsewhere); when disabled, custom key store operations return `501` instead of silently simulating.
- Technical implementation suggestions:
  - Split `CryptoService`: keep `ICryptoService` facade (public API unchanged), extract `SoftwareCryptoProvider`, `PasswordCryptoHelper` (Jasypt helpers, used by `PasswordService`/`TokenService`).
  - Dependencies: US-KMS-007, US-KMS-011, US-KMS-026.
- Acceptance criteria:
  - Given the default configuration, when running all existing operations, then results are identical to before the split.
  - Given a stub provider registered for a key store id, when a key is bound to it, then encrypt/decrypt go through the stub and no material is read from the DB.
- Estimated complexity: L
- Status (step 3.1): IMPLEMENTED — confirmed. `CryptoService` (707 → 222 lines) is now the `ICryptoService` facade: it keeps the Spring configuration (`allow-rsa-pkcs1`, `allow-rsa-oaep-sha1`, `app.kms.cache.key-ttl-seconds`), the three repositories and the audit based counters, and delegates to two new classes created lazily from its own fields (so `@InjectMocks` in `CryptoServiceTest` keeps working): `SoftwareCryptoProvider` (all JCA primitives, the parsed-key cache and the shared `SecureRandom`, code moved verbatim) and `PasswordCryptoHelper` (Jasypt encryptors/digesters, their cache, and `decryptKeyMaterial`). Public API, configuration and behavior are unchanged. Pending: 3.2 `CryptoProvider` interface + selection per key store, 3.3 `KeyMaterialStore`, 3.4 simulation gate (`app.kms.custom-key-store.simulation.enabled`).
- Status (steps 3.2-3.4): IMPLEMENTED — confirmed. **3.2** `CryptoProvider` interface (`service`): the primitives plus `id()` and `supportsKeyStore(Long)`; `SoftwareCryptoProvider` implements it; `CryptoProviderRegistry` collects the provider beans (none by default) and returns the one bound to a custom key store; `ICryptoService` gains the default methods `encryptDataForStore` / `decryptDataForStore` (they fall back to the regular calls), overridden in `CryptoService` to go through the registered provider; `EncryptionService` uses them (encrypt, decrypt, v2 decrypt) **only when the key has a `keyStoreId`**, so keys without custom store and the existing tests are untouched. **3.3** `KeyMaterialStore` interface (load material / public key, save, delete per key version) with `DbKeyMaterialStore` over `KmsKeyVersionRepository` (the master key converter of US-KMS-007 applies); it is the seam readers will move to in step 4 (US-KMS-032 part b), it is not wired into the services yet. **3.4** `app.kms.custom-key-store.simulation.enabled` (default **true** = current behavior): when false, `connectCustomKeyStore`, `encrypt`, `decrypt`, `sign` and `verify` of `CustomKeyStoreService` throw `FeatureNotEnabledException` instead of simulating (set false outside dev/demo; added to `key-service.yml` as true). **Not done:** sign/verify/generate and data-key paths do not use the provider yet (only encrypt/decrypt); the acceptance case "stub provider, no material read from the DB" needs the store wiring of step 4; no real HSM provider exists.

**US-KMS-031 — Consolidate controller boilerplate and error handling**

- Priority: MEDIUM
- Category: Refactoring
- Current situation: ~60 methods repeat tenant lookup, `resolveKeyId`, `try/catch(Throwable)`, audit; `resolveKeyId` outside `try` in several methods (CR-060).
- User story: As a maintainer, I want one place for context resolution, error mapping and audit, so that adding an endpoint cannot forget one of them.
- Functional requirements:
  - A `KeyAccessContext` argument (tenant, principal, ip, normalized key id) injected into controller methods through a `HandlerMethodArgumentResolver`.
  - Exceptions mapped centrally (`@ControllerAdvice` extending the existing handler) — no `catch (Throwable)`; `Error`s propagate.
  - Public API (routes, DTOs, status codes) unchanged.
- Technical implementation suggestions:
  - `KmsController` shrinks to delegating calls; reuse `KmsExceptionHandler`; create `KeyIdResolver` (moved from `DataKeyService#resolveKeyId`, WRN validated with `WrnBuilder`).
  - Dependencies: US-KMS-010 (audit aspect). Execute as mechanical refactoring after Phase 1-2 are stable.
- Acceptance criteria:
  - Given the existing controller tests (MockMvc), when run after the refactoring, then they pass unchanged (status codes and bodies identical).
  - Given a `resolveKeyId` error on `getAuditLogs`, when the call is made, then it returns the standard error body (not an unhandled exception).
- Estimated complexity: M
- Status: IMPLEMENTED — confirmed (partial). `KmsController`: the 62 `catch (Throwable)` blocks became `catch (Exception e) { return failure(e); }` (one place logs and maps the error; `Error`s propagate), the 59 audit calls became `audit(tenant, action, keyId)`, the 63 tenant lookups `tenant()`, and a small `KeyAccessContext` record (tenant, principal, ip, admin) is read by `accessContext()`; 18 methods resolved the key id and 30 read the tenant **outside** the `try` (CR-060): everything now runs inside it, so a resolution error returns the standard error body (including `getAuditLogs`), and `listRetirableGrants` (no `try` at all) is protected too. `KeyIdResolver` (new) holds the identifier resolution; `DataKeyService#resolveKeyId` delegates to it. Routes, DTOs, method signatures and status codes are unchanged. **Not done, deliberately:** (1) the `HandlerMethodArgumentResolver` for `KeyAccessContext` and the `@ControllerAdvice` — `KmsControllerTest` builds the controller with `standaloneSetup` and no resolver or advice, so removing the `try/catch` or changing the method signatures would break its 500/404 expectations; (2) controller calls still go through `dataKeyService.resolveKeyId` because the tests stub it.

**US-KMS-032 — Entity hygiene and single-source key material**

- Priority: LOW
- Category: Refactoring
- Current situation: `@Data` on JPA entities, key material duplicated on `KmsKey` and `KmsKeyVersion` (CR-063, CR-002, CR-020).
- User story: As a maintainer, I want entities with safe equality/printing and one place holding key material, so that bugs like stale-material reads cannot recur.
- Functional requirements:
  - `@Getter/@Setter`, id-based `equals/hashCode`, `@ToString.Exclude` for secrets and associations on `KmsKey`, `KmsKeyVersion`, `KmsAuditLog`.
  - Drop `KmsKey.keyMaterial` and `KmsKey.publicKey` after all readers use versions (US-KMS-011); `publicKey` may stay as a denormalized convenience only for the current version, maintained on rotation.
  - Schema migration scripted and reversible.
- Technical implementation suggestions:
  - Modify the three entities in `01-kms-jpa`, `KmsKeyMapper`, `KmsKeyVersionMapper`; migration script following the project's DDL practice (**to confirm**); adjust `validateBeforeSave` (material check moves to version).
  - Dependencies: US-KMS-007, US-KMS-011, US-KMS-012.
- Acceptance criteria:
  - Given the application starts against a migrated schema, when running the lifecycle operations, then they work without `KmsKey.keyMaterial`.
  - Given two `KmsKey` instances with the same id, when compared, then they are equal regardless of other fields.
- Estimated complexity: M
- Status (part a): IMPLEMENTED — confirmed. `KmsKey`, `KmsKeyVersion`, `KmsAuditLog`, `KmsKeyUsage`: `@Data` replaced by `@Getter @Setter @ToString`; `equals` is based on the persistent id only (an instance without id is equal only to itself) and `hashCode` is constant, so equality no longer depends on mutable fields or on secrets; the secret columns were already excluded from `toString`. No schema change. Part b (drop `KmsKey.keyMaterial`/`publicKey`) waits for step 4 of the P4 plan.
- Status (part b, release N): IMPLEMENTED (not compiled). **Decisions taken:** two releases; no entity field removed yet. (1) Readers: `DataKeyService` takes the KEK from the current key version (public key for asymmetric keys), `KeyManagementService#validateKey` and the pending-deletion material check use `currentMaterial(key)` (version first); both fall back to the copy on the key row when a key has no version row, so legacy keys and the existing tests (`DataKeyServiceTest` needs no change: its `@InjectMocks` leaves the optional version repository null) keep working. `getPublicKey`, `SigningService`, `EncryptionService` already read versions. (2) `KmsKey.validateBeforeSave` no longer requires material on the key row (the guarantee is the version). (3) `app.kms.key-material.legacy-column-write` (default **true**): when false, createKey, rotateKey and importKeyMaterial stop writing the copy on the key row. (4) `KeyMaterialBackfillRunner` (`app.kms.key-material.backfill-on-startup`, default false, idempotent): creates the missing version row of legacy keys that only hold material on the key row. **Release N+1 procedure (to run by you, in this order):** (a) set `backfill-on-startup=true`, start once, check the log line "key version row(s) created", unset it; (b) check `SELECT COUNT(*) FROM T_KMS_KEY k WHERE k.KEY_MATERIAL IS NOT NULL AND NOT EXISTS (SELECT 1 FROM T_KMS_KEY_VERSION v WHERE v.TENANT = k.TENANT AND v.KEY_ID = k.KEY_ID AND v.KEY_MATERIAL IS NOT NULL);` returns 0; (c) set `legacy-column-write=false` and run a full cycle (create, rotate, import, data key, validate); (d) once confirmed, remove `keyMaterial` and `publicKey` from `KmsKey` (code), then `ALTER TABLE T_KMS_KEY DROP COLUMN KEY_MATERIAL; ALTER TABLE T_KMS_KEY DROP COLUMN PUBLIC_KEY;` — reversible with `ALTER TABLE T_KMS_KEY ADD COLUMN KEY_MATERIAL BYTEA; ALTER TABLE T_KMS_KEY ADD COLUMN PUBLIC_KEY BYTEA;` plus the backfill SQL `UPDATE T_KMS_KEY k SET KEY_MATERIAL = v.KEY_MATERIAL, PUBLIC_KEY = v.PUBLIC_KEY FROM T_KMS_KEY_VERSION v WHERE v.TENANT = k.TENANT AND v.KEY_ID = k.KEY_ID AND v.VERSION_ID = k.CURRENT_VERSION_ID;` (column types and the `@Lob` mapping to be checked on your database before running). Not done: removal of the entity fields and the physical drop (step d), `MultiRegionService` still copies the key row material to replicas (multi-region is not operational, D-06), and `DbKeyMaterialStore` is still not used by the services (they read the version rows directly).

**US-KMS-034 — Move secrets and security settings out of the YAML**

- Priority: HIGH
- Category: Security
- Current situation: `key-service.yml` holds static `app.jwt.secretKey` and `app.feign.api.internal-key`; no settings exist for CORS, payload limits, authorization mode, master key, audit retention (CR-070).
- User story: As a platform operator, I want secrets injected from the environment/secret manager and all new security settings declared in the config file, so that secrets are not stored in the repository tree and can be rotated.
- Functional requirements:
  - Secrets read from environment variables with fail-fast when missing in non-dev profiles.
  - Include `app.feign.shouldNotFilterKey` (internal HMAC bypass key, currently the public literal `++SHOULD_NOT_FILTER$` in shared YAMLs, CR-075): refuse to start in non-dev profiles when it is the default; coordinate the `service-stack` fix (bind signature to method+path+timestamp, constant-time compare).
  - The config file gains the `app.kms.*` / `app.cors.*` keys introduced by stories 004, 006, 007, 008, 009, 017, 023, 028, 029 with safe defaults.
  - Rotation procedure for the JWT secret and internal key documented (accept old+new during a window).
- Technical implementation suggestions:
  - `AppProperties` (`@Validated`), `key-service.yml` (in `00-root/01-docker/config-files`), docker env. The JWT secret is consumed by the external service-stack library: rotation support must be checked there. Dependencies: none; do with US-KMS-008.
- Status: IMPLEMENTED — confirmed (partial). `SecurityConfig` supports `app.security.fail-fast` (new `AppProperties.securityFailFast`, default **false**): when true the application refuses to start if `app.feign.shouldNotFilterKey` is blank or still the well-known default, or if `app.jwt.secretKey` is missing or shorter than 32 characters; the error names the settings, never their values. Default false keeps the current warnings only, so no deployment breaks. **Not done (needs your action or a decision):** (1) moving the secret values out of `key-service.yml`: replacing them by `${ENV_VAR}` placeholders without default makes every environment lacking the variable fail at startup, so the values were not edited; the file still holds a static `app.jwt.secretKey` and `app.feign.api.internal-key` that should be rotated and injected from the environment/secret store; (2) a "prod profile" trigger (no profiles are defined in this service; enable `app.security.fail-fast=true` in the production environment); (3) master key checks (US-KMS-007 not done); (4) `@Validated` `AppProperties`; (5) the service-stack side of CR-075 (signature bound to method/path/timestamp, constant-time compare) and JWT secret rotation with an old+new window, which live in the external library; (6) the new `app.*` keys are not yet listed in `key-service.yml`.
- Acceptance criteria:
  - Given the `prod` profile and a missing master key/JWT secret variable, when the app starts, then it fails with an explicit message.
  - Given the YAML in the repository, when scanned, then it contains no secret value.
- Estimated complexity: S

---

**US-KMS-033 — Remove dead code and decide on multi-region keys**

- Priority: LOW
- Category: Refactoring
- Current situation: `RandomKeyController` fully commented; `ILicenseService`/`IKmsServiceApi` unused; `CiphertextEnvelope.VERSION_PREFIX` unused; commented blocks in security/expiry classes; multi-region replicas unusable (CR-032, CR-064).
- User story: As a maintainer, I want unused or non-functional code removed or explicitly gated, so that the codebase reflects what actually works.
- Functional requirements:
  - Delete dead classes/blocks listed above (after confirming no reference in other WAMS modules via search).
  - Multi-region endpoints: **decision D-06**: keep the routes (public API preserved) behind `app.kms.multi-region.enabled=false` (default) returning `501`; do not fix replicas unless a real multi-region requirement appears.
  - **Decision D-09**: remove the unused `c3p0` dependency from `03-kms-starter-parent/pom.xml` (a repository search shows it is referenced only in that pom; no c3p0 configuration exists; Hikari applies). Removal, not addition; validate with a startup run.
- Technical implementation suggestions:
  - Files: `controller/RandomKeyController.java` (and `RandomKey*` classes if nothing else uses them), `service/ILicenseService.java`, `service/IKmsServiceApi.java`, `MultiRegionService`.
  - Dependencies: run after Phase 2.
- Status: IMPLEMENTED — confirmed (partial). Removed: `ILicenseService` (empty), `IKmsServiceApi` (no reference in the KMS or in any WAMS module; the same-named classes under `10-edyra` are separate copies), `CiphertextEnvelope.VERSION_PREFIX`, the `c3p0` dependency of `03-kms-starter-parent/pom.xml` (D-09; no code or config references it — validate with a startup run). **Finding corrected:** `RandomKeyController` is **not** dead: only its imports/comments looked commented in the audit, it is an active `@RestController` on `/api/v1/private/key` implementing `RandomKeyServiceApi`; it was kept (deleting it would remove a public endpoint). Multi-region (D-06): `MultiRegionService` refuses `updatePrimaryRegion`, `replicateKey` and `synchronizeMultiRegionKey` with the new `FeatureNotEnabledException` when `app.kms.multi-region.enabled=false`; **the default is true (not false as in D-06)** because `KmsControllerTest` and `MultiRegionServiceTest` exercise these operations and the default would change current behavior — switch it to false by configuration when ready. The HTTP 501 status depends on the external exception handler (not changed; the exception carries `@MsgLocale("feature.not.enabled.exception")`). **Not done:** removal of commented-out blocks in security/expiry classes.
- Acceptance criteria:
  - Given a build after removal, when compiled, then there are no unresolved references.
  - Given multi-region disabled, when `replicateKey` is called, then HTTP 501 with an explicit message.
- Estimated complexity: S
