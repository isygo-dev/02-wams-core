# Edyra Pilot → Plan Core integration flow

This flow was traced from source. It is not a live-service verification; network, credentials, production job data, and
host builds were not available during this work.

| # | From → to | Transformation | Failure points / handling |
|---:|---|---|---|
| 1 | Pilot `TimetablePlanGenerationService.generate()` → `TimetablePlanRequestFactory.create()` | Maps selected timetable scope, school resources, tasks, slots, constraints and objectives to shared Planning IR. | Missing/invalid timetable input or unsupported planning semantics must fail before submission; source contains no live export verification. |
| 2 | `TimetablePlanRequestFactory.create()` → Pilot `PlanJobFeignService` (`PlanJobServiceApi`) | Sends a `PlanningRequest` using the Feign client configured for `/api/v1/private/plan/job`. | Feign connectivity, authentication, request validation, and server errors can fail the call. |
| 3 | Feign submit → Plan `PlanJobController` / `PlanJobService.submit()` | Tenant-scopes and validates request, assigns job identity, stores the request JSON and `CREATED` job, returns `202`/job DTO. | Invalid request, tenant mismatch, idempotency conflict, persistence failure, or unavailable Plan host. |
| 4 | `PlanJobService.submit()` → `JobDispatchService` | Publishes a pointer containing the persisted job ID (or schedules local bounded execution when Kafka dispatch is disabled). | Producer failure is recovered by dispatch state/recovery; local executor saturation is bounded. |
| 5 | `JobDispatchService` → `PlanJobKafkaProducer` | Serializes job ID and tenant as a lightweight Kafka message; request body is not sent to Kafka. | Broker/serialization/send failure; retry and dispatch recovery apply. |
| 6 | Kafka route → `PlanJobKafkaConsumerProcessor` | Converts Camel exchange payload to a job ID and invokes the worker processor. | Malformed payload follows the configured retry/dead-letter path; polling and solve execution must remain decoupled. |
| 7 | `PlanJobKafkaConsumerProcessor` → `JobProcessor.process()` | Loads job state, atomically claims it, loads persisted request, then transitions to solving. | Missing row, duplicate delivery, terminal state, claim race, unreadable request, or user stop. |
| 8 | `JobProcessor.process()` → `PlanningService.solve()` | Supplies request, cancellation token and progress listener; solver stage metrics are accumulated. | Validation/infeasibility errors become terminal states; transient solver-busy/shutdown releases claim for redispatch. |
| 9 | `PlanningService.solve()` → `SolveResult` | Normalizes/verifies/indexes, performs pre-solve checks, calls CP-SAT or Timefold, then independently validates a returned solution. | Guard timeout, cancellation, infeasibility, model invalidity, engine limit, or runtime exception. |
| 10 | `JobProcessor` → `PlanJob.resultJson` | Serializes final `SolveResult` and updates terminal status in one repository statement; stopped feasible results are retained while status is cancelled. | Conditional update can lose a state race; a single native update preserves status/result atomicity. |
| 11 | Pilot `TimetablePlanGenerationService.refresh()` → `applyResult()` | Polls/loads job result and maps successful solver assignments to Pilot timetable records. | Non-terminal status remains pending; failed/infeasible/cancelled result is not applied. |
| 12 | `applyResult()` → `TimeTable` / `TimeTableSlot` drafts | Converts assignments into Pilot draft entities for subsequent review/publication. | Mapping failures or stale entity references must not publish a partial timetable; exact production transaction behavior needs a live smoke test. |

Observed source names: the Pilot field is named `planJobClientFeignService`, while its type is `PlanJobFeignService`.
The Plan API path and `refresh()` result lookup are visible in source. No claim is made that an actual Pilot job was
submitted or refreshed in this environment.
