# Plan service + Edyra Pilot integration: fix / enhancement report

Date: 2026-12-02. Scope: `02-wams-core/08-plan-core` (CP-SAT engine, job pipeline), `10-edyra/03-edyra-pilot` (request building, apply, quality), and the deployed config in `00-root/01-docker/config-files`.

Evidence levels: **V** = read in code by me; **S** = reported by a sub-audit that read the code, not independently re-checked by me; **H** = hypothesis that needs a measurement. No code was changed and nothing was built or run.

## 1. Executive summary

1. **The real bottleneck is time-to-first-solution, not model build.** The recorded benchmark (`benchmarks.md`) shows `school-l` (960 tasks) and `school-xl` (2,880 tasks) returning `UNKNOWN` with zero solutions in 30 s. Model build is 32–900 ms. The engine has no constructive (greedy) heuristic and no default hint, so CP-SAT must find a first schedule unaided. Pilot also sends no hint on a fresh run (S, B9).
2. **The Pilot request is larger and harder than it needs to be**: every room with enough capacity is a candidate for every lesson, every session is a separate identical task, and there is no symmetry cut between sessions (S, B1–B3). This directly inflates the "optional intervals / ExactlyOne / Linear1" counts seen in the historical 281 s presolve.
3. **Objective handling is wrong in several places** (V): `BALANCED` never optimises with the shipped config, the `0` gap sentinel makes lexicographic tiers and "OPTIMAL" statuses inexact, and a parameter is ignored.
4. **Pilot has a resilience bug that loops forever**: any exception while applying a result rolls back the status change, and the 30 s poller retries it indefinitely (S, A1).
5. **Quick wins that are config-only**: see section 3.

## 2. Plan core (CP-SAT) findings

| ID | Sev | Ev | Location | Problem | Fix |
|---|---|---|---|---|---|
| P1 | High | V | `CpSatParameters.apply`, `plan-service.yml` `stop-after-first-solution: true` | `BALANCED` + `AUTO` resolves to `stopAfterFirstSolution` (`autoFeasibilityOnly`). With the shipped config every request that does not set `feasibilityMode=FORCE_OPTIMIZE` stops at the first feasible solution, so objectives (slot cost, preferences) are ignored. "Balanced" is really "fast". | Make `BALANCED` mean "first solution, then improve until time share / gap" (e.g. 30–40 % of the budget after the first solution, or stop at gap ≥ 5 %). Keep `FAST_FEASIBLE` as the stop-at-first profile. Set the yml accordingly. |
| P2 | High | V | `CpSatParameters.apply` (gap), `SolveRunner.runSingle` L154, `runSequential` L200/254, `gapReached` | `gapTolerance = 0` means "use `default-relative-gap` (1 %)" in `apply`, but `SolveRunner` treats `0` as "exact". Effects: (a) CP-SAT stops at 1 % gap and reports `OPTIMAL`, which `runSingle` does not downgrade because it tests `options.gapTolerance() > 0`; (b) in SEQUENTIAL mode non-last tiers pass `0.0`, so they get the 1 % gap and are then fixed with `expr == value`, which breaks the lexicographic guarantee that the class comment promises. | Resolve the effective gap once (`Applied.gap`) and use that value in all status decisions. Pass an explicit `0.0` for earlier tiers using a separate flag, not the sentinel. |
| P3 | Low | V | `SolveRunner.attempt` L279–280 | `hasObjective` is passed as literal `true` instead of the method argument, so for no-objective models `FORCE_OPTIMIZE` / `OPTIMAL_QUALITY` set a gap limit and the "no objective ⇒ feasibility" rule is bypassed. | Pass the parameter. |
| P4 | High | V | whole `solver/` package (grep: no greedy/constructive code) | No constructive heuristic. For L/XL, CP-SAT has no first-solution strategy tuned to the structure (class × teacher × room × slot). Result: 18 of 99 benchmark rows had no solution. | Add a fast greedy builder (most-constrained task first, earliest feasible slot, least-loaded teacher/room, respecting the index's candidates and class no-overlap). Feed it through `HintApplier.applyInitial` with `repair_hint`. Also use it as the fallback result when the time budget ends with `UNKNOWN`. Validate with `StructuralSolutionChecker`. |
| P5 | Med | V | `CpSatParameters` profiles | `FAST_FEASIBLE` only sets probing 1, symmetry 1, linearization 0. Nothing aimed at first-solution: no `use_ls`/`feasibility_jump` tuning, no `cp_model_presolve` limit, no `max_presolve_iterations`, no subsolver selection. | Benchmark on `school-l`: `num_workers` 8 with `subsolvers` including `feasibility_jump`, `core`, `quick_restart`; `search_branching=FIXED_SEARCH` with a decision strategy on `presence`/`start`; `cp_model_probing_level=0` and `max_presolve_iterations=2` for L/XL. Keep the profile only if first-solution time drops. |
| P6 | Med | V | `SolveRunner.runSequential` | One new `CpSolver` per tier: full presolve is repeated per tier (historical presolve was 281 s). Time split is equal (`remaining / (count - i)`), though tier 0 normally needs the most time. | Prefer WEIGHTED when coefficient range allows (the AUTO rule exists, check the 2^53 test). For SEQUENTIAL, give tier 0 ≥ 50 % and roll over. Consider one solve with `objective` swapped via solution callback + hints only when a model clone is cheap. |
| P7 | Med | V | `SolveRunner.attempt` L282 | `setLogSearchProgress(true)` is forced for every solve, to parse presolve timing. `plan-service.yml` also has `log-search-progress: true`, contradicting its own "FAST profile: false" comment. CP-SAT formats and emits logs for all of it. | Enable capture only when metrics are requested (bench / diagnostics), set the yml to `false`. Measure the difference on L before claiming a gain. |
| P8 | Low | V | `plan-service.yml` | `max-start-choices: 128` (default 256). Domains with more allowed starts fall back to plain interval domains. Fine, but note it changes propagation: re-benchmark when changing. | Keep; include in the benchmark matrix. |
| P9 | Med | V | `NoOverlapContributor.applyPairwise` | SOFT/RELAXABLE/explain `no_overlap` creates 2 bool vars + 3 constraints per conflicting pair, capped by `max-pairwise` (200,000). With a relaxable level in Pilot, class/teacher no-overlap at 960+ tasks reaches this cap or generates a very large model. | Use the global `NoOverlap` on the *hard* core and model only the relaxation as a separate penalty on a few relaxation literals per resource (group relaxation), or relax by dropping groups rather than per pair. |
| P10 | Med | V | `CpModelBuilder.createCandidates` | The presence/ExactlyOne structure is sound, but `atMostOnePerResource` and `createStartChoice` add per-task Booleans (`y_t_i`) on top of per-candidate Booleans. For slot-based tasks with k starts and R candidates the model is k + R Booleans plus a channel constraint. Intervals are optional per (candidate, task). | Check whether rooms can be modelled as a separate assignment (room chosen from a precomputed compatible set, one `AddElement`-style variable) instead of an optional interval per room per task. This needs the benchmark in section 6 before and after. |
| P11 | Med | V | `CpModelBuilder.createStartChoice` | `k > max-start-choices` silently drops the Boolean encoding; no metric tells the operator which tasks used which encoding. | Count and report in the model stats (`startChoiceTasks`, `plainDomainTasks`). |
| P12 | Info | V | `Plan config` | `limits.max-concurrent-solves` is derived as `cpus / max-workers`. With 16 cores that is 2 concurrent solves of 8 workers, which saturates all cores and competes with the REST/JDBC threads. This is the likely source of the 800 ms status latencies (H). | Reserve cores: `max-concurrent-solves` = 1 on a 16-core node or `worker-cap: 6`. Confirm with CPU/GC metrics. |
| P13 | Sec | V | `config-files/edyra-pilot-service.yml` | A static long-lived `Bearer` JWT is committed in the `app.feign.api.internal-key` setting (`"exp":"never"`). | Move to a secret/env var, rotate it. (Value deliberately not reproduced here.) |

## 3. Config-only quick wins (`config-files/plan-service.yml`)

1. `log-search-progress: false` (it contradicts the comment in the same block).
2. Decide the profile intent: change `stop-after-first-solution` only after P1 is fixed, otherwise requests still stop early.
3. `max-concurrent-solves: 1` (or lower `worker-cap` to 6) on a shared 16-core node; keep `max-workers` aligned.
4. Keep `max-poll-interval-ms` derived (≈ 71 min with defaults). It does cover long solves, so Kafka rebalances should not occur. Verify once in logs (F-05).
5. `recovery-interval-ms: 5000` sweeps are cheap if the queries are indexed (check the explain plan).

## 4. Edyra Pilot integration findings (S: sub-audit, code read)

### 4.1 Correctness and resilience

| ID | Sev | Location | Problem | Fix |
|---|---|---|---|---|
| A1 | High | `TimetablePlanGenerationService.refresh`/`applyResult`, `TimetablePlanRunFallbackPoller` | Any exception during apply rolls back the whole `@Transactional` refresh, so the status stays RUNNING/QUEUED and the poller re-downloads the result and request every 30 s forever. | Catch `RuntimeException` around apply, set `APPLY_FAILED` + error, save. Let only transient Plan errors propagate. |
| A2 | Med | `findRunsNeedingRefresh` (`order by updateDate asc`, 100) | Stuck runs never change `updateDate`, so they stay at the head and can starve newer runs. | `attempts` / `nextRefreshAt` with backoff, terminal status after max age. |
| A3 | Med | `refresh`, `generate`, `submit` | DB transaction and `PESSIMISTIC_WRITE` lock span up to 3 HTTP calls; no explicit Feign timeouts. | Do HTTP outside the transaction, short tx to re-check and apply. Configure `readTimeout` and `connectTimeout`. |
| A4 | Med | `generate` / `submit` | Check-then-act on `clientRef`; a lost race leaves a running Plan job with no Pilot record. No cancel endpoint. Two runs for the same school year can run at once, doubling CPU use. | Insert the run first as `SUBMITTING`, compensate by cancelling the job on failure, 409 when an active run exists, add cancel. |
| A5 | Med | `PlanJobEventConsumer` | Default Spring Kafka error handler (retries without back-off) and no DLT. | `DefaultErrorHandler` with exponential back-off, non-retryable for deserialisation errors. |
| A6 | Low | `findByTenantAndPlanJobId` | Case-sensitive tenant match while sibling queries use `lower()`. | Same predicate. |
| A7 | Med | `refresh` L456–460 | The INFEASIBLE diagnosis requests `include=diagnostics` only, so `job.getRequest()` is null: names are raw ids and the weekly-capacity fact is never produced. | `include=request,diagnostics`. |
| A8 | Med | `applyResult`, `reoptimize` | Every apply creates new DRAFT timetables for all classes and never supersedes old ones. | Archive previous drafts of the same year; in re-optimisation only create changed classes. |
| A9 | Med | `applyResult` | Requires all tasks assigned; every task is `required=true`. One unplaceable lesson means no timetable. | For the flexible level, make tasks optional with a prize and accept flagged partial plans. This also gives CP-SAT a trivially feasible start. |
| A10 | Low | `reoptimize` | All other classes' slots are locked; `resourceIds` maps all teacher/room roles to one slot resource. | Revisit when multi-class tasks arrive. |
| A11 | Low | `PlanRequestAssembler`, `SchoolSlotBuilder`, `CalendarBuilder` | Week anchoring (Sunday) is consistent but spread over four classes. DST week not tested. | One `PlanWeek.dateOf(day)` helper and a DST test. |
| A12 | Med | `SchoolResourceBuilder` | Dated unavailability, closed-room dates, holidays and A/B patterns are not sent to the solver; teachers/rooms with empty windows are dropped silently. The post-hoc validator then rejects the produced plan. | Send them as calendar exceptions (or pre-block slots) and emit a precheck warning listing what was dropped. |

### 4.2 Request model (drives solver size and speed)

| ID | Sev | Problem | Fix |
|---|---|---|---|
| B1 | High | `EligibilityBuilder.eligibleRooms` offers every room with enough capacity (labs, gyms…) to every lesson; `SchoolClass.homeRoom` is never used. | Default to `CLASSROOM` type, fix or prefer the home room for ordinary subjects, collapse interchangeable rooms into a capacity-N resource. |
| B2 | Med | Teacher list copied into every session task; same-teacher rule only from level 2 and only if `sessionsPerWeek > 1`. | Choose the teacher once per (requirement, class) (pre-assignment by balanced round-robin on remaining weekly capacity, or one group task), and let the solver pick slots and rooms. Use skills/tags selectors for payload size. |
| B3 | Med | `sessionsPerWeek` identical tasks without a symmetry cut. | `FINISH_START minLag 0` chain between identical sessions, plus a cut between classes with identical requirements. |
| B4 | Med | Consecutive sessions use `maxLag = 0`; nothing checks `sessionDuration % slotDuration == 0`, so a mismatch is infeasible and diagnosed as capacity. | Precheck, or relax `maxLag` to one slot. |
| B5 | Med | The only objective is `minimize_slot_cost` (earliest in the day). Gaps, subject spread and daily balance are measured by `TimetableQualityService` but never optimised. | Add `minimize_idle` and a soft per-subject-per-day cap; keep weights in one tier. |
| B6 | Low-Med (H) | Tier-0 soft preferences and tier-1 slot cost can force the engine to SEQUENTIAL (multiple presolves, split budget). | Benchmark a single tier with explicit weights (preference weight ≈ 10 × max slot cost). |
| B7 | Low | `PlanHorizonBuilder` includes `maxWeeklyMinutes`/`maxDailyMinutes` in the tick GCD, which can reduce the tick from 300 s to 60 s (5× more ticks). The GCD with 604800 can also yield a tick not dividing 86400. | Drop both from the GCD (floor the caps) and take `gcd(result, 86400)`. |
| B8 | Low-Med | One identical calendar per class; resources that no task can use are still sent; vacuous caps are emitted. | Deduplicate calendars, send only referenced resources, skip non-binding caps. |
| B9 | Med | `numWorkers=8` hard-coded, seed 42, no hint on fresh runs. | Hint from the previous successful timetable or from the P4 greedy; let Plan clamp workers; gap 0 only for levels 3 and 4. |
| B10 | Low-Med | `retryEssential` downloads the whole stored request just to look for an objective, then rebuilds a fresh request from live data. | Decide from run mode/profile; derive the essential request from the stored one. |

### 4.3 Java and persistence efficiency

| ID | Sev | Problem | Fix |
|---|---|---|---|
| C1 | Med-High | `findAllWithRulesByTenantAndSchoolYear` does not fetch the rules: up to 3T lazy queries per request build and per validation. | `@EntityGraph` / `@BatchSize(100)` or per-collection `join fetch`. |
| C2 | High | Validation loads all slots of the tenant on every call (`findAllWithTimetableByTenant`) and scans them per slot; `classSize` runs a query per slot. | Query only slots of the relevant teachers/rooms and status; index slots by teacher and room once; hoist `classSize` and use a count query. |
| C3 | Med | `findScheduleCandidatesByTenant` fetches two collections in one query (row multiplication) and is called about five times per flow; `approveReplacement` loads all to find one. | Batch the second collection, add `findByTenantAndCode`, cache maps per request. |
| C4 | Med | Slot persistence: `allocationSize=1` sequences, `@OneToMany @JoinColumn` plus a writable slot column cause about 3 statements per slot (1,000–3,000 slots per run). | `allocationSize=50`, set `slot.timetable` at build time, enable JDBC batching and `order_inserts`. |
| C5 | Low-Med | `lower(tenant)=lower(...)` defeats the `(tenant, …)` indexes. | Store normalised tenant or add functional indexes. |
| C6 | Low | UI throttle is per JVM, each poll takes a lock and a tx (A3). | Read-only status from the UI; let the event/poller do the refresh. |
| C7 | Low | `TimetableQualityService.analyze` rebuilds request-wide maps per class. | Compute once per run. |

### 4.4 Result quality scoring

D1 `preferenceSatisfactionRate` is always null (tasks carry no preferences; they travel as SOFT constraints). D2 `unplannedTasks` is always 0 (see A9) and `softViolationCount` drops resource-scoped violations. D3 the gap metric counts lunch/recess breaks as gaps. D4 room utilisation divides one class's minutes by a room's whole-week availability. D5 run-level tier values are copied into every class's quality JSON. D6 (H) `@Data` on bidirectional lazy entities: check `equals/hashCode/toString` exclusions. Fixes: derive satisfaction from `softViolations` or by evaluating windows; compute idle inside teaching windows; compute room utilisation once per run; mark tiers as run-level.

## 5. Recommended order of work

1. **Correctness, small changes**: P2, P3, A1, A2, A7, A6, B4 precheck, P13.
2. **Time-to-first-solution** (the L/XL failure): B1, B3, B2, then P4 (greedy hint), then P5 experiments. Re-run the benchmark after each.
3. **Quality semantics**: P1 with the profile definitions, P6, B5, B6, D1, D3.
4. **Pilot efficiency**: C1, C2, C3, C4, A3.
5. **Operations**: section 3 config, P7, P12, A4 (cancel + single active run).

## 6. How to validate (no claim without a baseline)

- Re-run the existing bench matrix (`bench` profile, `school-m/l/xl`) with the expanded CSV columns; add per-proto constraint counts (linear, bool-or, exactly-one, interval, no-overlap, cumulative) as the existing analysis already asks.
- Add a Pilot-shaped fixture (anonymised `GET /{id}/request`); the synthetic school files do not model rooms-by-type.
- Success criteria: L returns a feasible plan within the budget in ≥ 9/9 runs; XL within 2× the budget; objective of M unchanged or better; no change in feasible/infeasible verdicts on the existing fixtures.
- Unit tests: gap/status resolution (P2), tick GCD (B7), apply-failure handling (A1), week/DST helper (A11).
- Do not change the symmetry cuts, room defaults or hints without proving they preserve at least one optimal solution (B1 defaults and B3 chains are valid cuts only under the stated assumptions: identical sessions, rooms with equal compatibility).

## 7. Limits of this review

Read in full by me: `CpModelBuilder`, `SolveRunner`, `CpSatParameters`, `ResourceModelBuilder`, `NoOverlapContributor`, parts of `HintApplier`, `SolverOptions`, the deployed yml, and the existing audit/benchmark docs. Not read by me: `CandidateIndexBuilder`, `TierObjectiveBuilder`, `JobProcessor`, `PlanJobService`, Kafka routes, UI module. The Pilot section comes from the sub-audit. Test and runtime behaviour were not exercised (Maven is run by the owner).

## 8. Implementation status (2026-12-02, not compiled or run)

| Item | Status | Notes |
|---|---|---|
| P2 gap/status, P3 hasObjective | Done | `CpSatParameters.effectiveGap`, exact earlier tiers, `CpSatEffectiveGapTest` |
| P7 forced solver log | Config only | `plan-service.yml` `log-search-progress: false`; the forced capture in `SolveRunner` is kept (needed for metrics) |
| New: hints disabled symmetry detection | Done | `SymmetryDetector` ignored tasks/resources of ANY initial assignment; now only locked ones (test updated/added) |
| P4/B9 greedy warm start | Done (Pilot side) | `GreedyHintBuilder`, unlocked hint in `PlanRequestAssembler`; calendars not modelled, the solver repairs |
| B1 room narrowing | Done, levels 1-2 only | home room (if unique) then CLASSROOM type |
| B3 session symmetry chain | Done | after the consecutive block |
| B7 tick GCD | Done | |
| A1/A2 apply loop | Done | 3 attempts then `APPLY_FAILED` (in-memory counter) |
| A4 single active run, cancel | Done (backend) | `POST /plan/{runId}/cancel`, 409 `run.alreadyActive`; no UI button yet |
| A5 Kafka consumer | Done | poison pill skipped, refresh failures left to the poller |
| A6, A7 | Done | |
| A3 HTTP outside the DB lock | Not done | needs a refactor into fetch / apply phases; Feign timeouts added in `edyra-pilot-service.yml` instead |
| C1 profile rules N+1 | No change needed | the three collections already have `@BatchSize(64)` (sub-audit was wrong here) |
| C2 validation slot load | Partly | only SCHEDULED slots are loaded (`findAllWithTimetableByTenantAndStatus`); per-slot scans remain |
| C3 teacher fetch | Not done | changing the fetch plan risks `LazyInitializationException` outside transactions |
| C4 slot insert statements | Config only | JDBC batching + ordered inserts in `edyra-pilot-service.yml`; `allocationSize` left at 1 because `ddl-auto: update` does not change an existing sequence's increment |
| P1 BALANCED semantics, B5/B6 objective, D1-D5 scoring | Not done | need product decisions or a benchmark |
| PlanPrecheck + dialog | Done | see section 4 and the dialog changes |

### Update: second batch (A3, A12, D1-D5, cancel button), not compiled or run

- **A3 done:** `refresh()` now reads status/result/request first, outside any transaction, then runs a short `TransactionTemplate` step that takes the row lock and applies. `getRunForUi` and `refreshForPlanJobEvent` lost their outer `@Transactional` (they would have swallowed the new boundary). Without a `PlatformTransactionManager` (unit tests) the apply step runs inline.
- **A12 done as warnings, not as solver input:** the plan is a one-week template, so dated unavailability cannot be sent to the solver. The pre-check now lists teachers and rooms dropped for lack of weekly availability and teachers whose dated unavailability is not applied.
- **D1-D5 done:** preference rate from SOFT `preferred_windows` constraints, soft violations without a task id counted by resource, gaps exclude configured breaks, room utilisation measured on every slot of the run, tier values flagged as run-level.
- **Cancel button:** `TeachingPlanningSection` (confirm dialog, calls `cancelPlan`).

### Update: engine-side greedy heuristic (not compiled or run)

`GreedyConstructor` builds a schedule over the pruned `CandidateIndex` (start slots/runs, per-candidate calendars, durations,
resource capacity, non-SOFT `no_overlap` groups, all four precedence types, requirement counts) and `HintApplier.applyGreedy`
gives it to CP-SAT as a hint (`repair_hint`). It runs only when the request has no initial solution and has at least
`app.plan.cpsat.greedy-hint-min-tasks` (100) tasks; it is bounded by `greedy-hint-millis` (3000) and switched off with
`greedy-hint: false`. A failure of the heuristic never fails the solve. The log shows `greedy hint: placed X/Y tasks in N ms`,
which is the first thing to read in the next bench run (a low X/Y means the structure needs a smarter ordering).

### Update: third batch ("do all"), not compiled or run

| Item | Result |
|---|---|
| Room narrowing at all levels | Done: every level except the simplified retry (`PlanMode.ESSENTIAL`, which restores full room freedom) |
| B2 teacher once per class/subject | Done for levels 1-2 only and never in the retry: least-loaded qualified teacher by weekly minutes. Ignores teacher capacity and availability, so an INFEASIBLE result at these levels may come from the restriction |
| A8 supersede drafts | Done: DRAFT timetables of earlier runs for the same classes are archived when a run is applied (`findSupersedableDrafts`) |
| P5 large-model presolve | Done: from 30,000 variables, 1 presolve pass and a 10 s probing limit (`large-model-*` properties). Bench `school-l` (39k variables) will show the effect |
| Greedy repair (ejection chains) | Done, see the previous section |
| B10 retryEssential from run mode | Not done: the request download is also needed by the failure diagnosis, so there is nothing to save |
| A9 partial plans | Not done: every lesson is `required`; accepting incomplete plans means optional lessons with a prize and an objective, a model change that needs its own decision and benchmark |
| P1 BALANCED, B5/B6 objective | Not done: the Pilot sets the feasibility mode explicitly, so P1 only affects direct API callers; new objective terms need a benchmark and a weighting decision |
| B8 calendars/resources, C3 teacher fetch, C4 allocationSize | Not done: low payoff, or risk without running the code (C4 also needs a DB migration) |
