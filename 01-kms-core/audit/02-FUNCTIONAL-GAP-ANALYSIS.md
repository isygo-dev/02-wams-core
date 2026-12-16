# 02 — Functional Gap Analysis

Based on the full trace of the implementation (controllers → services → repositories/entities). Only features relevant to WAMS are listed. Status legend: **Implemented** (works end-to-end as designed), **Partial** (exists but incomplete or incorrect), **Missing**. Finding ids refer to `01-CODE-REVIEW.md`; story ids to `03-ENHANCEMENT-USER-STORIES.md`.

Relevance rule: a capability is recommended only if WAMS services (IMS, token/JWT, secrets of other services) plausibly need it. AWS-only constructs are explicitly marked **Not recommended**.

## 1. Key lifecycle

| Feature | Current Status | Identified Gap | Recommendation |
|---|---|---|---|
| Key creation (symmetric, RSA, EC, HMAC) | Implemented | Material stored in clear (CR-002) and duplicated on key + version; EXTERNAL keys also get random material (CR-021). SM2 declared but throws "not yet supported". | Encrypt at rest (US-KMS-007); no material for EXTERNAL (US-KMS-012). Hide/remove `SM2` from the enum exposed by the API until supported. |
| Enable / disable key | Implemented | Cached stale status (CR-040); no concurrency control (CR-041). | US-KMS-005, US-KMS-015. |
| Key versioning | Partial | Versions are created by rotation, but sign/MAC/data-key/verify ignore versions (CR-020); current version can be disabled (CR-025). | US-KMS-011, US-KMS-015. |
| Disable / enable a version | Implemented | No "at least one usable version" rule; no cache eviction; no audit of failures. | US-KMS-015. |
| Manual key rotation | Partial | Works for encrypt/decrypt only; no effect on signing/MAC/data-key KEK (CR-020). | US-KMS-011. |
| Automatic rotation (job) | Partial | NPE when period null aborts the tenant (CR-024); stale cached query (CR-040); no lock across nodes (CR-041); old versions never retired. | US-KMS-014, US-KMS-028. |
| Rotation settings (enable/disable/period) | Partial | Boolean reference compare, enabling triggers an immediate rotation, description update wipes the rotation settings (CR-024). | US-KMS-014. |
| Key expiration | Partial | `validTo`/expiration model stored but not enforced in crypto operations; notification job is a no-op (CR-027). | US-KMS-017. |
| Scheduled deletion / pending deletion | Partial | No state guard, window reset on repeated call, no in-use check for keys referenced by token configs (CR-025, CR-026). | US-KMS-015, US-KMS-016. |
| Cancel scheduled deletion | Implemented | Correct state transition (→ `DISABLED`, as in AWS); affected by cache staleness (CR-040). | US-KMS-005. |
| Permanent destruction (job) | Partial | Grants, policy and key-store links are not removed; no audit; no zeroization; relies on possibly stale cached status (CR-026, CR-040). | US-KMS-016. |
| Key metadata (description, alias, tags) | Partial | Alias re-targeting without check, denormalized alias not maintained, wrong exception on duplicate (CR-028); duplicate tags → 500 (CR-033). | US-KMS-018. |
| Import key material (BYOK) | Partial (broken) | Private wrapping key returned to caller (CR-001); flow blocked by `hasImportedMaterial()` right after creation; imported bytes never used by crypto ops (CR-021). | US-KMS-001 then US-KMS-012. |
| Delete imported key material | Partial | Clears key row only, not the version. | US-KMS-012. |
| Listing (keys, aliases, versions, tags, grants) | Partial | Offset tokens that can raise 500 (CR-029), entities with material loaded (CR-051), stale cache (CR-040). | US-KMS-027, US-KMS-005. |

## 2. Cryptographic operations

| Feature | Current Status | Identified Gap | Recommendation |
|---|---|---|---|
| Encrypt / decrypt (symmetric AES-GCM) | Partial | Silent empty ciphertext on failure (CR-003); ambiguous AAD encoding (CR-011); algorithm spec mandatory even though unused for symmetric keys; no payload size limit (CR-008). | US-KMS-003, US-KMS-009, US-KMS-022. |
| Encrypt / decrypt (asymmetric RSA hybrid) | Partial | Hybrid RSA-OAEP + AES-GCM works; PKCS1 v1.5 allowed and unknown specs fall back silently (CR-010). EC encryption is correctly refused. | US-KMS-023. |
| DEK generation (`GenerateDataKey`, `…WithoutPlaintext`) | Partial | Wrapped with `KmsKey` material (v1) not the current version; blob has no envelope so decrypt works only by brute force over versions (CR-020, CR-030); failure returns empty map (CR-003). | US-KMS-011, US-KMS-020. |
| DEK key pair (`GenerateDataKeyPair`, `…WithoutPlaintext`) | Partial (EC broken) | `"ECC"` is not a JCA name → every EC request fails; plain variant returns no plaintext private key; no usage check (CR-023). | US-KMS-021. |
| KEK / envelope encryption | Partial | Concept implemented (KMS key wraps data key) but not version-aware; no re-wrap tool (`ReEncrypt` not implemented). | US-KMS-011, US-KMS-019, US-KMS-020. |
| ReEncrypt | Missing | Endpoint exists, throws `ReEncryptNotImplementedException` (CR-031). Needed to migrate data after rotation or key change. | US-KMS-019. |
| Digital signature / verification | Partial | Sign and verify use the first material, not the version (CR-020); no check that the requested algorithm matches the key spec; no `MessageType` (raw/digest) — only raw messages (acceptable; optional). | US-KMS-011 (version-aware + algorithm vs spec validation). |
| HMAC generate / verify | Partial | Version-unaware (CR-020); constant-time compare already used. | US-KMS-011. |
| Get public key | Missing (stub) | Returns an empty byte array (CR-022). | US-KMS-013. |
| Hashing / password digests | Implemented (Jasypt-based, tenant digest config) | Encryptor rebuilt per request (CR-050). Functional behaviour OK. | US-KMS-026 (performance only). |
| Key derivation (HKDF, etc.) | Missing | No consumer identified in the module. | **Not recommended** now (no demonstrated need). |
| Secure random | Partial | Works (`SecureRandom`) but size unbounded (CR-008). | US-KMS-009. |
| Algorithm catalogue | Partial | `AlgorithmMapper` offers `SIGN/ENCRYPT` algorithm lists; not enforced on requests. | US-KMS-023, US-KMS-011. |

## 3. Security and access control

| Feature | Current Status | Identified Gap | Recommendation |
|---|---|---|---|
| Authentication (JWT) | Implemented via external `JwtKmsAuthFilter` (not inspected) | Security chain contains an ambiguous `requestMatchers("**").permitAll()` (CR-007). Algorithm whitelist/audience checks live in the external library: to be verified, not assumed. | US-KMS-008 and verification task in the plan. |
| Tenant isolation | Implemented | Tenant from authenticated context; all lookups tenant-scoped. Minor gaps: grant revoke/retire ignore the key id (CR-013), orphan rows after delete (CR-026). | Preserve; US-KMS-016, US-KMS-006. |
| Key ownership | Missing | No owner / admin / user separation per key; any tenant principal can administer any key (CR-004). | US-KMS-006. |
| Key policies | Partial (stored, never evaluated) | Only lock-out check at write time (CR-004). | US-KMS-006. |
| Grants | Partial (stored, never evaluated) | Same; revoke/retire not bound to key; retirable list mapping bug (CR-013). | US-KMS-006. |
| Role-based permissions / API permissions | Missing | `ApiPermission` model/repo exist; enforcement commented out (CR-007). | US-KMS-006, US-KMS-008. |
| Service-to-service authentication | Missing / unknown | Public token endpoint trusts caller-supplied `isAdmin`/authorities (CR-006). No distinction between user token and service identity in this module. | US-KMS-004, US-KMS-006. |
| Audit trail | Partial | Success only, written by controller, `errorMessage` unused, double entry on `generateRandom`, synchronous insert on hot path, no tenant-wide query (CR-009). | US-KMS-010. |
| Key material at rest protection | Missing | Clear text in DB (CR-002). | US-KMS-007. |
| Secrets in logs | Defect | Generated passwords/OTP and request DTOs logged (CR-005). | US-KMS-002. |
| Input validation / limits | Partial | Missing on crypto DTOs, `generateRandom` unbounded (CR-008). | US-KMS-009. |
| CORS / perimeter | Defect | `allowedOrigins("*")` (CR-007). | US-KMS-008. |

## 4. Infrastructure and extensibility

| Feature | Current Status | Identified Gap | Recommendation |
|---|---|---|---|
| Cryptographic provider abstraction | Missing | JCA calls inside `CryptoService`; no SPI (CR-065). | US-KMS-030. |
| HSM / external key store | Partial (simulation only) | In-memory, no real routing, not persisted, accepts any password hash (CR-065). | Do not extend the simulation; US-KMS-030 defines the abstraction first. |
| Key storage abstraction | Missing | Entities accessed directly from every service; duplicate material on key and version (CR-002, CR-020). | US-KMS-007 (single store, encrypted), US-KMS-032. |
| Multi-region keys | Partial (unusable) | Replica rows without versions, same DB (CR-032). Not meaningful for a single-deployment WAMS. | US-KMS-033: hide/deprecate unless a real multi-region requirement exists. |
| Caching | Defect | Stale entities, no eviction on write, key material cached (CR-040). | US-KMS-005, US-KMS-026. |
| Persistence / concurrency | Partial | No `@Version`, read-write transactions everywhere (CR-041, CR-042). | US-KMS-015, US-KMS-025. |
| Background processing | Partial | Per-tenant loops, no per-key isolation, cluster behaviour unknown (CR-054, CR-041). | US-KMS-028. |
| Configuration management | Partial | Few externalized settings (cache only); no settings for max payload, deletion window, expiry warning, audit retention, CORS. | Introduced progressively by US-KMS-008/009/017/029. |
| Integration with WAMS IAM / other services | Partial | Feign to IMS (app parameters) and MMS (mail); notification for key expiry not wired (CR-027); no IAM-based authorization (CR-004). | US-KMS-006, US-KMS-017. |
| Error handling | Partial | Same `catch (Throwable)` in every controller method; typed exceptions hidden by wrapping (CR-030, CR-060). | US-KMS-031. |

## 5. Non-KMS capabilities hosted in the module

The module also contains the former WAMS "key/password/token" services (password and OTP generation and verification, access tokens, token configs, incremental code generator, `RandomKey`). They are outside the KMS-key domain but share the process, the cache and the logs.

| Feature | Current Status | Identified Gap | Recommendation |
|---|---|---|---|
| Password / OTP / QR code lifecycle | Implemented | Credentials in logs (CR-005); public `access` endpoint trusts client privileges (CR-006). | US-KMS-002, US-KMS-004. |
| JWT token config & build (`TokenService`, `TokenConfigService`) | Implemented | Dependency on KMS key not protected against deletion (CR-026). | US-KMS-016. |
| Random key store (`RandomKeyController`) | Dead code | Controller entirely commented out. | US-KMS-033 (remove). |
| License service | Dead code | Interface only. | US-KMS-033. |

## 6. Features deliberately NOT recommended

| AWS KMS capability | Reason |
|---|---|
| Key derivation, key agreement (ECDH), SM2 | No identified WAMS consumer; adds attack surface. |
| Cross-region replication with real region topology | WAMS runs as one deployment; current implementation is unusable anyway. Re-evaluate only on an explicit requirement. |
| XKS / CloudHSM clusters | Only the provider abstraction (US-KMS-030) is recommended, not new simulated stores. |
| Grant tokens | `grantTokens` fields exist in DTOs but are ignored; implement only if US-KMS-006 shows a need for delegated, short-lived access. |
