# 06 — Decisions Log

Decisions taken to unblock the backlog (files 03, 04, 05). Each is reflected in the corresponding story. Revisit only if the stated assumption changes.

| ID | Question | Decision | Rationale | Stories |
|---|---|---|---|---|
| D-01 | Default input limit for encrypt/sign/MAC | **4096 bytes** (configurable: `app.kms.max-input-bytes`); decrypt ciphertext ≤ 6144; request body cap 64 KiB | AWS-compatible; forces envelope encryption (data keys) for larger data and bounds CPU/memory | 009, 044 |
| D-02 | Default deletion window 7 → 30 days | **Accept**, new schedules only; existing pending keys untouched | Safer default, no retroactive effect | 041 |
| D-03 | Rotation restrictions (symmetric only, ≥ 90 days) | **Accept for new settings**; existing asymmetric/HMAC/short-period rotations grandfathered with a warning; flags `allow-asymmetric=false`, `min-period-days=90` | Avoids silently stopping rotation already relied upon | 042, 014 |
| D-04 | Where the master key lives | **Environment/secret-store variables**, multiple ids (`active-id`), Base64 256-bit; fail fast if missing in non-dev; HSM later via provider SPI | No new dependency, supports master-key rotation, consistent with US-KMS-034 | 007, 034, 030 |
| D-05 | Key "expired" state | **No new enum value**; derived from `validTo`, `expired=true` in DescribeKey, `KeyExpired` error on new operations | Avoids schema/enum change and client breakage | 017 |
| D-06 | Multi-region keys | **Keep routes, disabled by default** (`app.kms.multi-region.enabled=false`, HTTP 501); no fix of replicas | Preserve public API without exposing a broken feature | 033 |
| D-07 | New dependency for BYOK RSA-AES key wrap | **None**; JDK 17 `AES/KWP/NoPadding` | AGENTS rule: no dependency without need | 052 |
| D-08 | Optional stories 048 (digest signing), 052 (hybrid import) | **Deferred**; implement on demand | No identified WAMS consumer | 048, 052 |
| D-09 | `c3p0` dependency | **Remove** (referenced only in the pom; Hikari in use) | Dead dependency, smaller attack surface | 033 |
| D-10 | Custom key store simulation | **Flag-gated** (`...simulation.enabled`, true in dev only); otherwise HTTP 501 | Stop presenting a fake HSM as real | 030 |
| D-11 | Hazelcast cache provider | **Remove the setting**; local Caffeine only, no caching of key state/authz | Config is dead today; shared cache of key state is a security risk | 005 |
| D-12 | Rollouts needing coordination | Authorization `permissive` → `enforce` after one release; `app.kms.access.trust-client-claims=false` by default; principal naming `user@tenant` / `svc:<name>`; service-managed keys (US-KMS-049) approved | Safe migration; names agreed with IMS before writing policies | 004, 006, 049 |
| D-13 | Delete of a key already pending deletion (`deleteKey`) | Add `app.kms.deletion.enforce-waiting-period` (default **false** = legacy, immediate); recommended true in production | A key already has to be PENDING_DELETION; forcing the date would break callers that rely on immediate cleanup | 041 |
| D-14 | Unsupported policy conditions | Evaluate StringEquals/StringLike/ForAllValues:StringEquals on encryption context and caller tenant; **ignore with a warning** the others (no rejection at put) | Existing policies stay valid; the validator already accepts a wider operator set | 046 |
| D-15 | US-KMS-030 (crypto provider SPI) and US-KMS-031 (controller consolidation) | **Deferred**: pure refactors without functional gain; too risky to do without compiling and running the tests | Do them in a dedicated, compiled and tested change | 030, 031 |
| D-16 | US-KMS-032 (drop duplicated key material / entity hygiene) | **Deferred**: removing columns is destructive and needs a migration plan and a release where nothing reads `KmsKey.keyMaterial` | Data-loss risk | 032 |
| D-17 | Server-side resolution of admin/authorities (US-KMS-004) | **Trusted-caller mode instead of an IMS lookup**: `app.kms.access.require-trusted-caller=true` honors the claims only when `X-API-KEY` equals the KMS internal key (sent by identity-service through the shared Feign interceptor); default false until verified | No IMS client in this module; the shared key already proves a service caller | 004 |
| D-18 | Default key policy at key creation (US-KMS-006) | **Not added**: a key without policy keeps legacy access and tenant administrators are covered by the evaluator | A default policy changes what every new key allows | 006 |

Remaining external verifications (cannot be decided from this repo): behaviour of `JwtKmsAuthFilter` (algorithms, audience, tenant claim) and exposure of `/api/v1/public/**` at the gateway.
