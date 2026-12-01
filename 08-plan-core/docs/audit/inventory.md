# Plan Core component inventory

Status is based on source inspection. No Maven build or host smoke run has been recorded; source presence is not a
compile or runtime verification.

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
| `PlanJobService` / `PlanJobController` | Tenant-scoped submit, status, request, result, stop and cancellation endpoints. | REST API persists `CREATED` jobs and returns identifiers for polling. | Status/result reads hit PostgreSQL; no status cache is present. |
| `JobDispatchService` / `JobDispatchRecovery` / `JobProcessor` | Dispatches jobs, claims work, solves, persists terminal state and recovers stale/undispatched jobs. | Kafka and bounded local-executor modes share `JobProcessor`. | Kafka job topic is configured for sequential job processing; solver work must not run on the consumer poll thread. |
| `PlanJobKafkaProducer` / `PlanJobKafkaConsumerProcessor` | Sends job-id pointers and hands deliveries to the processor. | Asynchronous job mode. | Broker delivery/retry/DLQ behavior is separate from solve runtime; measure it independently. |
| `PlanLogKafkaProducer` / log consumer | Publishes best-effort progress and lifecycle logs; consumer stores them in Cassandra. | Used by `JobProcessor` and the separate log route. | Logs are best effort and should not block solve callbacks; do not put raw solver logs into PostgreSQL results. |
| Pilot `TimetablePlanGenerationService` / `TimetablePlanRequestFactory` | Converts timetable-generation requests into the shared planning IR and later maps results into Pilot drafts. | Pilot integrates through the Plan Feign API. | Actual production request exports were not available during this implementation; synthetic benchmark inputs are explicitly marked. |
| Observability (`StageTimer`, `PlanStageMetrics`) | Captures per-solve wall stages and exports bounded Micrometer stage/size measurements. | `PlanningService` and `JobProcessor`; metric tags exclude tenant and job ID. | Build, `/actuator/prometheus`, heap/GC, JDBC and API latency remain unverified. |

## Engine v2 source-presence checklist

These are source-presence checks only, not verified build status. The listed classes and contributor packages exist in
the current Plan Core tree.

| Work package named in `ENGINE_V2_DESIGN.md` §10 | Source status |
|---|---|
| `CpModelBuilder` | Written; build/runtime unverified |
| `SymmetryBreakingModule` | Written; build/runtime unverified |
| `SetupCircuitModule` | Written; build/runtime unverified |
| `PreSolveAnalyzer` | Written; build/runtime unverified |
| `PlanningSolutionValidator` | Written; build/runtime unverified |
| `TimefoldSolverEngine` | Written; build/runtime unverified |
| `solver/family/*Family` | Written; build/runtime unverified |
| `solver/cpsat/contrib/*Contributor` | Written; build/runtime unverified |
| `solver/timefold/contrib/*TimefoldContributor` | Written; build/runtime unverified |
