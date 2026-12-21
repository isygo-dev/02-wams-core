# Factory load benchmark (Lot 0, scenario S2)

Measures whether Plan Core solves the multi-project factory model of the Workforce production plan
(`04-plan/01-workforce/docs/plans/multi-project-production-planning.md`, lot L0-B4) in an acceptable time. It decides the
go / no-go of palier 1.

## What is generated

`examples/bench/generate-factory.js` writes one `PlanningRequest` (schema 2.0). Default parameters (scenario S2):

| Item | Value |
|---|---|
| Lines | 15, one optional **run** task per line and shift (`required=false`, prize 10 / 50 / 100) |
| Horizon | 28 days × 3 shifts of 8 h, tick 60 s (same tick as Workforce) |
| Operators | 2 to 4 optional **operator** tasks per run, each with ~30 eligible employees out of 120 |
| Machines | 45, each run picks 1 machine among 2 to 3 alternatives (shared machines exist) |
| Employees | 120, two rotating days off per week (`unavailable`) |
| Dependencies | every 5th line needs the two previous lines in the same shift (`START_START`, `IMPLIES`) |
| Constraints | one `same_presence` (tag prefix `run-`) + one relaxable `cumulative_target` per line and week |

Default output (`node generate-factory.js`): **1 260 runs, 3 780 operator tasks, 5 040 tasks, 165 resources, 61
constraints, ≈ 113 000 employee candidates, ≈ 2 MB**. (The plan's first estimate of ~11 000 tasks was too high: one
machine per run and 3 operators on average.)

```powershell
cd 08-plan-core\examples\bench
node generate-factory.js --out factory-s2.json                      # S2, 28 days
node generate-factory.js --days 7 --out factory-s2-7d.json          # one rolling window
node generate-factory.js --lines 8 --employees 60 --out factory-s.json   # reduced
```

Options: `--days --lines --machines --employees --tick --seed --time --out`. Seeded, reproducible. The files are **not
committed**.

## What it does not model (so the real model is heavier)

Team role per operator (forbidden employee/team pairs), per-operator breaks, daily/weekly rest and load constraints,
skill filtering beyond the fixed eligibility list, preferences, fairness objectives. Treat the measures below as a
**lower bound**; keep a margin (factor ≈ 2) when comparing with the thresholds.

## How to run

Same mechanism as the other benchmarks (`docs/optimization/benchmarks.md`): add the generated file to the host's
`bench.yml` like the existing cases and run the `bench` profile, **or** submit it once through the service
(`POST /api/v1/private/plan/job`) and read the result. Run at least three times with `deterministic=false`,
`numWorkers=8`, `maxTimeSeconds=300`; record JVM, OR-Tools version and hardware.

## Results to record

| Date | Variant | Tasks | Boolean vars | Constraints | Presolve (s) | First solution (s) | Within 1 % (s) | Best gap at 300 s | Heap (MB) | Status |
|---|---|---|---|---|---|---|---|---|---|---|
| _to fill_ | S2 28 d | 5 040 | | | | | | | | |
| _to fill_ | S2 7 d | | | | | | | | | |

## Decision

Thresholds proposed by the plan (to be confirmed with production): first solution **≤ 60 s**, acceptable solution
(gap ≤ 5 % or no improvement for 60 s) **≤ 5 min**, for the 28-day horizon.

| Outcome | Action |
|---|---|
| Both thresholds met | **Go** palier 1 with the baseline model (one run task + operator tasks linked by `same_presence`). |
| Threshold missed | Mitigations, in this order: (1) shrink the eligibility lists (skills, availability, team) before sending; (2) enable rolling windows (lot L12: 7-day windows, 2-day overlap, frozen overlap, final stock carried over); (3) evaluate a model with **one task per run carrying several resource requirements** (removes the operator tasks and `same_presence`, but needs a new import/verifier path and loses per-operator breaks): record the decision, it is outside the plan's scope. |
| Still above the thresholds with a 7-day window | **No-go**: report to the owner before lot L1. |

Record the final decision and its figures here (date, author, variant, result).
