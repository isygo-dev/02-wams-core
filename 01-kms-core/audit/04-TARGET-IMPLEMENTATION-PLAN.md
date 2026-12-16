# 04 — Target Implementation Plan

Companion of `03-ENHANCEMENT-USER-STORIES.md`. One story = one Claude Code session; tests first, minimal change, existing public APIs preserved unless marked **BREAKING**.

## 1. Recommended implementation sequence

Rule of thumb: stop the bleeding (leaks, silent data loss), then make state/caching trustworthy, then authorization, then correctness of lifecycle/crypto, then performance, then refactoring.

| Order | Story | Why here |
|---|---|---|
| 1 | US-KMS-001 Private wrapping key leak | S, independent, removes an active secret leak |
| 2 | US-KMS-002 Secrets out of logs | S, independent |
| 3 | US-KMS-003 Crypto fails loudly | S, stops silent data loss |
| 4 | US-KMS-008 Security perimeter + US-KMS-034 secrets/config | S each, verify early (gateway assumptions) |
| 5 | US-KMS-009 Input validation and limits | S |
| 6 | US-KMS-004 Public access endpoint privileges | M, needs IMS coordination → start the discussion in parallel at step 1 |
| 7 | US-KMS-005 Safe caching | M, prerequisite for everything stateful (006, 015, 016, 026) |
| 8 | US-KMS-010 Audit trail | M, needed to audit denials/system jobs |
| 9 | US-KMS-011 Version-aware crypto | M, core correctness; unlocks 012, 013, 019, 020, 021 |
| 10 | US-KMS-013 GetPublicKey | S, quick win on top of 011 |
| 11 | US-KMS-014 Rotation settings/job | S |
| 12 | US-KMS-015 State machine + `@Version` | M (schema change) |
| 13 | US-KMS-007 Encrypt key material at rest | L (schema/format change + migration; decision on master key location needed) |
| 14 | US-KMS-006 Authorization (session A: evaluator + crypto paths) | XL part 1 |
| 15 | US-KMS-006 (session B: admin paths, grants fixes, enforce mode) | XL part 2 |
| 16 | US-KMS-012 BYOK end-to-end | M, depends on 001, 007, 011 |
| 17 | US-KMS-016 Complete deletion | S |
| 18 | US-KMS-018 Alias consistency | S |
| 19 | US-KMS-017 Expiry enforcement + notification | M |
| 20 | US-KMS-023 Strict algorithm specs | S |
| 21 | US-KMS-020 Envelope v2 | M (**format BREAKING for new ciphertexts**) |
| 22 | US-KMS-022 AAD encoding | S (rides on envelope v2) |
| 23 | US-KMS-021 GenerateDataKeyPair | S |
| 24 | US-KMS-019 ReEncrypt | M |
| 25 | US-KMS-025 Transactions | S |
| 26 | US-KMS-026 Parsed-key cache | M |
| 27 | US-KMS-027 Listing/pagination | M |
| 28 | US-KMS-028 Jobs | M |
| 29 | US-KMS-029 Counters + retention | M |
| 30 | US-KMS-031 Controller consolidation | M, mechanical, after behavior is stable |
| 31 | US-KMS-030 Provider/store abstraction | L |
| 32 | US-KMS-032 Entity hygiene / single-source material | M (schema change) |
| 33 | US-KMS-033 Dead code / multi-region decision | S |

Quick wins that can be shipped independently as soon as validated: 001, 002, 003, 008, 009, 013.

## 2. Dependency graph (story → depends on)

```
001 ─────────────┐
002              │
003 ─────────────┼─► 011 ─► 013
008, 009         │     ├─► 012 (also needs 001, 007)
004 (IMS)        │     ├─► 019 (also 006, 020)
005 ─► 006 (also 010)  ├─► 020 ─► 022
   │    └► 015, 016, 018, 026, 027, 028
010 ─► 006, 014, 016, 028, 029
007 ─► 012, 026, 027, 030, 032
011 ─► 017 (also 012), 021 (also 020), 030, 032
014, 016, 017 ─► 028
```

Logical groupings (can share a branch/PR series):
- **Secret hygiene**: 001, 002, 003
- **Perimeter and inputs**: 008, 009, 004
- **State and cache integrity**: 005, 015, 010
- **Key material model**: 011, 007, 012, 013, 032
- **Authorization**: 006 (+ 010, 005)
- **Lifecycle**: 014, 016, 017, 018
- **Crypto formats**: 020, 022, 023, 021, 019
- **Performance**: 025, 026, 027, 028, 029
- **Structure**: 030, 031, 033

## 3. Potential breaking changes

| Story | Change | Who is affected | Mitigation |
|---|---|---|---|
| 001 | `ImportParametersResponse.wrappingKey` no longer contains `privateKey` | clients that (wrongly) used the private key | Intended; re-issue parameters for in-flight imports |
| 004 | `isAdmin`/`authorities` ignored on the public access endpoint | IMS/login clients relying on the claims | Config flag `app.kms.access.trust-client-claims` (default false), deploy with IMS change; temporarily true only for the trusted caller |
| 006 | Authorization enforced (403) | all callers of keys with a policy; keys without policy after `enforce` | Two-step rollout `permissive` → `enforce`; metric of would-be denials in permissive mode; default policy for new keys |
| 008 | CORS restrictions, swagger off in prod | browser clients, API docs | Configure `app.cors.allowed-origins` per environment |
| 009 | Stricter validation (400 instead of 500/accepted) | clients sending oversized or malformed requests | Default limits generous (64 KiB); configurable |
| 011 | Sign/MAC/data-key start using the **current version** instead of the first material | signatures/MACs created before rotation | `verify`/`verifyMac` keep trying enabled versions when no version is provided; `keyVersionId` optional additive fields |
| 012 | EXTERNAL keys created without material | none expected (flow was blocked) | — |
| 015 | `409` on invalid transitions and concurrent updates; disabling the current version rejected | clients/admin UIs that re-ran schedule deletion or disabled current versions | Document error codes; UI to handle 409 |
| 017 | Expired keys refused for new operations | keys with `validTo` in the past | Notification phase first (7/1 days); enforcement behind `app.kms.expiry.enforce=true` |
| 020, 022 | New ciphertext/data-key format and AAD encoding | consumers that parse the blob themselves (should treat it as opaque); older KMS nodes in a rolling deploy | Decrypt supports legacy forever; write v2 only after all nodes run the new code (feature flag `app.kms.envelope.write-version=1|2`) |
| 023 | Unknown/unsupported algorithm specs rejected; PKCS1 v1.5 off | clients that pass arbitrary strings or use PKCS#1 v1.5 | Flags `app.kms.crypto.allow-rsa-pkcs1`; release notes |
| 027 | Opaque `nextToken`, `totalGrantCount` null | clients that built tokens manually | Accept numeric legacy tokens for one release |
| 032 | Drop `KmsKey.keyMaterial/publicKey` | any direct DB reader/report | Announce; scripted migration |
| 033 | Multi-region endpoints disabled (501) | any user of replicas (unusable today) | Confirm with product owner first |

## 4. Migration considerations

1. **Schema changes** (follow the project's existing DDL practice — not visible in this repo, to be confirmed): `@Version` on `kms_key`/`kms_key_version` (US-KMS-015); wider material columns and format marker (US-KMS-007); `lastExpiryNotificationDate` (US-KMS-017); usage table (US-KMS-029); removal of material columns on `kms_key` (US-KMS-032). Every script must be idempotent and run before the application version that needs it (expand → migrate → contract).
2. **Key material encryption (US-KMS-007)**: self-describing format lets old (clear) and new rows coexist; run the migration job once, verify counts, keep a verified DB backup before the run; the master key must be backed up separately and its loss means loss of all keys (document recovery procedure).
3. **Ciphertext compatibility**: never remove legacy decoding (US-KMS-020/022); ciphertext produced today must stay decryptable for the life of the platform or until ReEncrypt has migrated the data.
4. **Cache removal (US-KMS-005)** increases DB read load on the hot path until US-KMS-026 is in place: deploy 005 and 026 close together, or accept a short-TTL read-through cache for **immutable** data only.
5. **Rolling deployments**: keep the envelope v2 writer disabled until all nodes understand v2.
6. **Authorization rollout (US-KMS-006)**: run `permissive` in production for at least one release cycle, review the "would-deny" log/metric per tenant, create policies for existing keys (script from key creator found in the audit log), then switch to `enforce`.
7. **Audit data**: existing `kms_audit_log` rows stay valid; new columns (outcome/error code) must be nullable/defaulted (`SUCCESS`) for old rows.
8. **IMS coordination** for US-KMS-004 (authorities source) and for the principal naming used in policies (US-KMS-006): agree the principal format (e.g. `user@tenant`, `svc:<name>`) before writing policies.
9. **Configuration facts now known** (`00-root/01-docker/config-files/key-service.yml`): PostgreSQL, `ddl-auto: update`, Flyway disabled → schema changes of this plan must become Flyway migrations and `ddl-auto` move to `validate` (CR-071); Quartz JDBC non-clustered → set clustering before relying on jobs multi-node (US-KMS-028); Hazelcast provider configured but Caffeine bean wins (US-KMS-005); static JWT/Feign secrets (US-KMS-034); `@Lob` → `oid` on PostgreSQL (US-KMS-007/032).
10. **Still to verify** (external to this repo): behavior of `JwtKmsAuthFilter` (algorithm whitelist, audience/issuer, tenant claim vs requested tenant) and how `/api/v1/public/**` is exposed at the gateway.

## 4b. Decisions taken

All open questions of files 03/05 were decided; see `06-DECISIONS.md` (D-01 … D-12). Stories reflect them.

## 5. Definition of done — complete enhancement initiative

Security
- [ ] No API response, log line or `toString` contains private keys, key material, import tokens, passwords or OTP.
- [ ] Key material is encrypted at rest under a master key held outside the database; legacy clear rows migrated.
- [ ] Every key operation is authorized (policy/grant/role) in `enforce` mode and every outcome (success, failure, denial) is audited exactly once.
- [ ] No private route is reachable without authentication; CORS restricted by configuration.
- [ ] Token-minting endpoint derives privileges server-side (or only from a trusted service principal).

Correctness
- [ ] Encrypt/decrypt, sign/verify, MAC, data keys and data key pairs use and report the correct key version; rotation affects all of them.
- [ ] BYOK flow (parameters → import → use → delete material) works end-to-end.
- [ ] `GetPublicKey`, `GenerateDataKeyPair` (RSA and EC) and `ReEncrypt` are functional.
- [ ] Lifecycle transitions are validated, concurrent changes return 409, expiry is enforced and notified, permanent deletion leaves no orphan.
- [ ] No cache can serve a stale key state, grant, policy or version.
- [ ] Ciphertexts produced before the initiative still decrypt.

Quality and performance
- [ ] Crypto primitives never swallow exceptions or return empty results.
- [ ] Read paths run in read-only/no transaction; listing does not load key material; jobs are cluster-safe and isolate failures per key.
- [ ] Controller boilerplate consolidated; dead code removed; entities safe for `equals/hashCode/toString`.
- [ ] Provider SPI in place with the software provider as default behavior-preserving implementation.
- [ ] All existing public routes and DTO fields still work (additive changes only, except the items listed in section 3).
- [ ] Each story merged with its own unit tests (business logic) and MockMvc tests (controllers) per project rules, and a short release note listing configuration flags introduced.
