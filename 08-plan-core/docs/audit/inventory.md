# Plan Core component inventory

Status is based on source inspection, the scoped Plan Core reactor (779 tests passed), a focused Plan host package
build, and a host startup attempt on port 40417. The host started but unauthenticated health/submit requests redirected
to `/login`, and startup logged an unresolved `key-service` hostname; authenticated job processing and Kafka integration
remain unverified.

| Component | Role and dependencies | Real usage / reuse | Limits and current evidence |
|---|---|---|---|
| Request IR (`02-plan-shared`, `dto.request`) | Immutable planning request, domain, tasks, resources, slots, constraints, objectives and solver options. | Shared by REST, Pilot Feign API, solver pipeline and persisted JSON. | Extensible maps remain opaque outside declared semantics; inputs are bounded by `PlanLimitsProperties`. |
| `PlanningRequestValidator` | Structural and request-limit checks. | Submit/validate APIs and `PlanningService` before normalization. | Does not establish feasibility; engine and model limits still apply. |
| `DomainNormalizer` | Adds defaults and normalizes request-level fields into `PlanningProblem`. | `PlanningService.compile`; shared before either engine. | Must preserve original user semantics; normalization cost is included in the `normalize` stage. |
| `ProblemVerifier` | Checks cross-references, supported family/engine combinations and objective ranges. | `PlanningService.compile` before candidate generation. | Family support differs between CP-SAT and Timefold. |
| `CandidateIndexBuilder` / `CandidateIndex` | Converts request entities and viable combinations into indexed candidate and domain arrays. | Shared preprocessing for both engines and presolve analysis. | Candidate growth is combinatorial; estimate/limit rejection occurs before model creation. |
| `ModelCostEstimator` | Estimates variable, interval, and constraint cost for request guards. | Called with index construction and during validation. | Estimates are not the built/presolved model counts; compare them before tuning. |
| `PreSolveAnalyzer` | Exact structural infeasibility checks and diagnostic core generation. | Runs after compile/index and before the concurrency guard. | Only handles encoded structural checks; CP-SAT remains authoritative for general feasibility. |
| `SolveConcurrencyGuard` | Bounds concurrent solves and limits queue wait. | Acquired by `PlanningService` before engine solve. | Protects in-process capacity, not multiple replicas collectively. |
| `CpModelBuilder` and structural modules | Builds OR-Tools CP-SAT variables, intervals, core constraints, objectives, hints and optional symmetry/setup structures. | `CpSatSolverEngine` uses the builder; `SetupCircuitModule` and `SymmetryBreakingModule` are conditional model modules. | Model expansion and objective-term volume are the primary P0/P2 measurement targets. |
| Constraint families and contributors | `solver/family/*Family` provides engine-neutral validation/preprocess/estimate/check semantics; `solver/cpsat/contrib/*Contributor` adds CP-SAT constraints. | Registered through family and contributor registries and invoked by the builder. | The Timefold contributor set is smaller; do not infer cross-engine support from a family class alone. |
| Objective families and contributors | Defines shared objective semantics and per-engine expression/scoring generation. | Objective registry feeds CP-SAT and Timefold engines. | Large expanded objectives can dominate presolve; objective terms should be measured per model. |
| `SolveRunner` / `CpSatSolverEngine` | Applies solver parameters, progress/cancellation callbacks, performs CP-SAT search and extracts result metrics. | Selected by `SolverRegistry` for `cp_sat`. | Native OR-Tools behavior is runtime/platform dependent; presolve log values are parser-derived. |
| `TimefoldSolverEngine` | Solves supported requests with Timefold and translates score/result metrics. | Selected by `SolverRegistry` for `timefold`. | Not a drop-in for every CP-SAT feature; use `ProblemVerifier` capability checks. |
| `PlanningSolutionValidator` | Recomputes solution validity independently of the solver result. | Applied by `PlanningService` to returned solutions. | Adds post-search CPU proportional to the returned assignment and enabled checks. |
| `PlanJobService` / `PlanJobController` / `PlanJobPayload` | Tenant-scoped submit, lightweight status, optional request/result/diagnostics inclusion, stop and cancellation endpoints; large JSON lives in a shared-PK payload table. | REST submission persists a `CREATED` job and request payload, then returns identifiers. `GET /{id}/status` avoids payload columns. | Status/result reads still hit PostgreSQL; progress is instance-local and no status cache is present. |
| `JobDispatchService` / `JobDispatchRecovery` / `JobProcessor` | Dispatches, claims and solves jobs; applies attempt markers, worker leases/heartbeats, owner-guarded terminal writes, bounded worker-loss retry and hard timeouts. | Kafka and bounded local-executor modes share the processor; recovery runs every five seconds by default. | Kafka processing remains sequential and synchronous through the consumer processor; max poll interval is sized to exceed the configured solve and recovery window. Broker behavior is unverified. |
| `PlanJobKafkaProducer` / `PlanJobKafkaConsumerProcessor` / `PlanJobTerminalEventPublisher` | Sends job-id/tenant/attempt pointers, claims deliveries, and emits payload-free terminal events after committed state changes. | Asynchronous job mode with bounded retries, DLQ handling, and best-effort event publication. | Kafka broker delivery/retry/DLQ and event arrival have not been live-tested; Pilot fallback polling covers lost events. |
| `PlanLogKafkaProducer` / log consumer | Publishes best-effort progress and lifecycle logs; consumer stores them in Cassandra. | Used by `JobProcessor` and the separate log route. | Logs are best effort and should not block solve callbacks; do not put raw solver logs into PostgreSQL results. |
| Pilot `TimetablePlanGenerationService` / `TimetablePlanRequestFactory` / `PlanJobEventConsumer` | Converts timetable-generation requests into shared planning IR, follows Plan events/status, and maps results into Pilot drafts. | Pilot uses Plan Feign APIs, a terminal-event consumer, and a 30-second fallback poll for non-terminal runs. | Actual production request exports were not available; synthetic benchmark inputs are explicitly marked, and event-to-draft application remains unverified. |
| Observability (`StageTimer`, `PlanStageMetrics`) | Captures per-solve wall stages and exports bounded Micrometer stage/size measurements. | `PlanningService` and `JobProcessor`; metric tags exclude tenant and job ID. | `/actuator/prometheus`, heap/GC, JDBC and API latency remain unverified. |

## Engine v2 source-presence checklist

The listed classes and contributor packages exist and compile in the current Plan Core starter module; the scoped
starter test suite passes. Runtime engine selection and end-to-end host integration remain unverified.

| Work package named in `ENGINE_V2_DESIGN.md` §10 | Source status |
|---|---|
| `CpModelBuilder` | Compiled; CP-SAT behavior covered by the scoped tests |
| `SymmetryBreakingModule` | Compiled; runtime benchmark impact unmeasured |
| `SetupCircuitModule` | Compiled; runtime benchmark impact unmeasured |
| `PreSolveAnalyzer` | Compiled and covered by the scoped tests |
| `PlanningSolutionValidator` | Compiled and exercised through solver tests |
| `TimefoldSolverEngine` | Compiled and covered by Timefold subset/capability tests |
| `solver/family/*Family` | Compiled and covered by family tests |
| `solver/cpsat/contrib/*Contributor` | Compiled and covered by contributor tests |
| `solver/timefold/contrib/*TimefoldContributor` | Compiled and covered by Timefold tests |
