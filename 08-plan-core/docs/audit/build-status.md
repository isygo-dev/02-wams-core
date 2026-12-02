# Build and smoke status

Status: **benchmark results owner-confirmed accepted on 2026-12-01; standard module builds and host smoke tests not run
here**. The accepted raw CSV is not present in this checkout. Benchmark acceptance does not verify Kafka job processing
or the submit/get/result host smoke flow.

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

P0 instrumentation and the bench profile have been exercised through `PlanningService`, and the owner confirms the
benchmark is accepted. The accepted CSV is not present in this checkout. These runs do not verify the PostgreSQL JSONB
persist-stage update, since the runner bypasses `JobProcessor`.

The checked-in benchmark matrix contains 12 inputs, including scaled synthetic school requests. The accepted run's
exact matrix revision and row count are not present in this checkout; see `docs/optimization/benchmarks.md`.

The source audit confirms that Engine v2 classes exist. Their presence does not establish that either Maven reactor
compiles or that CP-SAT loads and completes a job at runtime.
