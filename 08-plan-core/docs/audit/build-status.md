# Build and smoke status

Status: **not run**. Per the implementation-plan execution rule, Maven builds are run by the project owner. No build or
host smoke result is claimed by this audit.

| Repository / module | Required order | Build status | Host / smoke status |
|---|---:|---|---|
| Plan `01-plan-jpa` | 1 | Not run | N/A |
| Plan `02-plan-shared` | 2 | Not run | N/A |
| Plan `03-plan-starter-parent` | 3 | Not run | N/A |
| Plan `04-plan-starter-ui` | 4 | Not run | N/A |
| Plan host `04-plan-service` | 5 | Not run | Not started; submit/get/result Kafka smoke pending |
| Pilot `01-pilot-jpa` | 1 | Not run | N/A |
| Pilot `02-pilot-shared` | 2 | Not run | N/A |
| Pilot `03-pilot-starter-parent` | 3 | Not run | N/A |
| Pilot `04-pilot-starter-ui` | 4 | Not run | N/A |
| Pilot host `01-pilot-service` | 5 | Not run | Not started |

This file is intentionally a status record, not a substitute for the first clean build. After the owner runs the build
order from `poster/implementation-plan/P0-baseline-and-instrumentation.md`, update each row with the command, outcome,
and any compile/wiring errors. Record the Plan dependency startup and `POST /api/v1/private/plan/job/submit`,
`GET /{id}`, and `GET /{id}/result` smoke outcomes separately.

P0 instrumentation, benchmark runner/profile, and audit documents are present in source. The bench profile and
PostgreSQL JSONB stage update have not been built or executed; benchmark measurements are intentionally marked pending
in `docs/optimization/benchmarks.md`.

The source audit confirms that Engine v2 classes exist. Their presence does not establish that either Maven reactor
compiles or that CP-SAT loads and completes a job at runtime.
