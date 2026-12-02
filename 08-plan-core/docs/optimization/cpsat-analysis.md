# CP-SAT model composition analysis

## Evidence status

This is a source-level composition audit accompanied by a measured synthetic benchmark (see
[benchmarks.md](benchmarks.md) and its raw CSV). Actual model counts and objective-term totals are recorded per
input/configuration/repeat; the CSV does not break constraints down by proto type or family. The historical
39,004-variable and 281-second presolve figures in `enhancement.md` describe the earlier model and must not be
presented as v2 results.

| Evidence | Status | Notes |
|---|---|---|
| Synthetic request inputs and matrix | Available | See `examples/bench/` and `bench.yml`; the XL requests exercise the candidate guard |
| 2026-12-02 synthetic run | Recorded, raw artifact preserved | 126 rows with model counts, objective terms, status, timing, and runtime metadata; no per-family/proto breakdown |
| v2 model composition | Source-audited | The builder and contributor paths below identify where measurements must be attributed |
| Before/after optimization comparison | Pending | Requires a comparable pre-optimization run on the same fixtures and runtime |

## Model construction map

| Model component | Source path | Composition to report from an accepted run |
|---|---|---|
| Candidate index | `03-plan-starter-parent/src/main/java/eu/isygoit/solver/index/CandidateIndexBuilder.java` | Enumerated and surviving task/requirement/resource candidates, plus per-task start domains |
| Core task and resource variables | `.../solver/cpsat/CpModelBuilder.java`, `.../solver/cpsat/ResourceModelBuilder.java` | Task presence/start/end variables, start-choice literals, candidate-presence literals, intervals |
| Resource constraints | `.../solver/cpsat/ResourceModelBuilder.java`, `.../solver/cpsat/contrib/NoOverlapContributor.java`, `.../solver/cpsat/contrib/ResourceCapacityContributor.java` | Unary no-overlap intervals and cumulative capacity constraints |
| Constraint families | `.../solver/cpsat/contrib/*Contributor.java` | Constraint count and model-proto case by family; separate hard, relaxable, soft, and explain formulations |
| Objective families | `.../solver/cpsat/objective/*Contributor.java`, `.../solver/cpsat/TierObjectiveBuilder.java` | Terms and bounds by tier, including built-in selection and relaxation tiers |
| Search and presolve | `.../solver/cpsat/SolveRunner.java`, `.../solver/cpsat/CpSatParameters.java` | Presolve, search, first-solution and total time under the exact profile and wall budget |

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

1. Instrument candidate/index counts, variables by type, and constraints by proto case/family; the current CSV only has
   aggregate counts and is preserved under `docs/optimization/results/`.
2. Record objective terms and bounds per tier rather than only the current total terms/objective.
3. Use these measurements to prioritize candidate pruning, start-domain compression, constraint reformulations, and
   controlled solver-profile changes. Do not claim a before/after speedup without a comparable baseline.
