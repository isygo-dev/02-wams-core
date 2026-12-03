# CP-SAT model composition analysis

## Evidence status

This is a source-level composition audit accompanied by a measured synthetic benchmark (see
[benchmarks.md](benchmarks.md) and its raw CSV). Actual model counts and objective-term totals are recorded per
input/configuration/repeat; the CSV does not break constraints down by proto type or family. The historical
39,004-variable and 281-second presolve figures in `enhancement.md` describe the earlier model and must not be
presented as v2 results.

| Evidence                             | Status                           | Notes                                                                                                              |
|--------------------------------------|----------------------------------|--------------------------------------------------------------------------------------------------------------------|
| Synthetic request inputs and matrix  | Available                        | See `examples/bench/` and `bench.yml`; recorded XL rows built and searched rather than hitting the candidate guard |
| 2026-12-02 synthetic run             | Recorded, raw artifact preserved | 126 rows with model counts, objective terms, status, timing, and runtime metadata; no per-family/proto breakdown   |
| v2 model composition                 | Source-audited                   | The builder and contributor paths below identify where measurements must be attributed                             |
| Before/after optimization comparison | Pending                          | Requires a comparable pre-optimization run on the same fixtures and runtime                                        |

## First-solution evidence

The 2026-12-02 scaled-school rows isolate the current large-instance bottleneck more clearly than the total duration:

| Input                          |                                             Built model | Model build range |     Search range | Outcome                                   |
|--------------------------------|--------------------------------------------------------:|------------------:|-----------------:|-------------------------------------------|
| `school-l.json` (960 tasks)    |  39,165 variables, 12,753 constraints, 10,560 intervals |          32–60 ms | 18,943–30,196 ms | 9/9 CP-SAT runs `UNKNOWN`, zero solutions |
| `school-xl.json` (2,880 tasks) | 175,133 variables, 95,873 constraints, 89,280 intervals |        192–899 ms | 30,164–31,282 ms | 9/9 CP-SAT runs `UNKNOWN`, zero solutions |

These are three repeats each at one, four, and eight workers under the 30-second budget. On these fixtures model
construction is not the dominant cost; the search consumes the budget without producing a first incumbent. The Pilot
job's 631 ms `BUILD` event has the same interpretation: CP-SAT emits it after model construction, and prior `SEARCH`
events were emitted only when a solution callback ran. A search-start event is now emitted before each CP-SAT attempt,
so zero-incumbent jobs will report `SEARCH`. The data identifies time-to-first-solution as the next P2 target, but does
not identify a safe formulation or profile change by itself.

## Model construction map

| Model component                  | Source path                                                                                                                                                     | Composition to report from an accepted run                                                                |
|----------------------------------|-----------------------------------------------------------------------------------------------------------------------------------------------------------------|-----------------------------------------------------------------------------------------------------------|
| Candidate index                  | `03-plan-starter-parent/src/main/java/eu/isygoit/solver/index/CandidateIndexBuilder.java`                                                                       | Enumerated and surviving task/requirement/resource candidates, plus per-task start domains                |
| Core task and resource variables | `.../solver/cpsat/CpModelBuilder.java`, `.../solver/cpsat/ResourceModelBuilder.java`                                                                            | Task presence/start/end variables, start-choice literals, candidate-presence literals, intervals          |
| Resource constraints             | `.../solver/cpsat/ResourceModelBuilder.java`, `.../solver/cpsat/contrib/NoOverlapContributor.java`, `.../solver/cpsat/contrib/ResourceCapacityContributor.java` | Unary no-overlap intervals and cumulative capacity constraints                                            |
| Constraint families              | `.../solver/cpsat/contrib/*Contributor.java`                                                                                                                    | Constraint count and model-proto case by family; separate hard, relaxable, soft, and explain formulations |
| Objective families               | `.../solver/cpsat/objective/*Contributor.java`, `.../solver/cpsat/TierObjectiveBuilder.java`                                                                    | Terms and bounds by tier, including built-in selection and relaxation tiers                               |
| Search and presolve              | `.../solver/cpsat/SolveRunner.java`, `.../solver/cpsat/CpSatParameters.java`                                                                                    | Presolve, search, first-solution and total time under the exact profile and wall budget                   |

For each input/configuration/repeat, report candidate estimates beside actual model stats; a future instrumentation
change should break proto constraints down at least into linear, bool-or, exactly-one, interval, no-overlap, cumulative,
and circuit. The current CSV includes objective term counts, status, objective/bound/gap, heap snapshot, stages,
profile, JVM, OR-Tools version, and host. Avoid comparing runs with different runtime or solver settings as if they
were a controlled before/after result.

## Source-level findings

- Candidate generation and pruning happen before CP-SAT variables are created in `CandidateIndexBuilder`. The checked-in
  benchmark guide contains estimates for fixture candidate counts, but these are not actual surviving-index or model
  counts.
- `PreferredWindowsContributor` can reuse existing start-choice literals when a task uses slot choices and all surviving
  candidate durations are equal. Free-start tasks and variable-duration candidates retain the existing formulation.
  The current baseline does not isolate this formulation; quantify any effect with a controlled before/after run.
- Objective contributors build expressions through `LinearExprBuilder` in `ObjectiveTerms.Accumulator`; tier expressions
  are combined by `TierObjectiveBuilder`. The installed OR-Tools 9.15.6755 builder was inspected and coalesces repeated
  variable coefficients, removes zero coefficients, and emits variables in deterministic index order. A second custom
  coalescing map would duplicate that behavior; re-check the library behavior if the OR-Tools version changes.
- Setup circuits are isolated in `SetupCircuitModule`; their cost should be reported only for requests that actually
  reference a setup matrix.

## Measurements still required

1. Re-run the benchmark matrix to capture the expanded CSV fields for surviving candidates, Boolean/integer variables,
   first-solution time, solutions, branches, conflicts, and presolved sizes. The preserved 2026-12-02 CSV predates
   those columns. Constraints by proto case/family remain uninstrumented.
2. Record objective terms and bounds per tier rather than only the current total terms/objective.
3. Use these measurements to prioritize candidate pruning, start-domain compression, constraint reformulations, and
   controlled solver-profile changes. Do not claim a before/after speedup without a comparable baseline.
