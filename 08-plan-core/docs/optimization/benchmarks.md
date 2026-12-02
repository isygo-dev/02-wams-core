# Optimization benchmark baseline

## Running

The `bench` profile runs `BenchmarkRunner` directly against `PlanningService`; it does not submit jobs through Kafka.
The runner reads the case/configuration matrix from the host's `bench.yml`, runs four configurations with three
deterministic repeats per input/configuration, and appends rows to `build/benchmarks.csv` by default. It records stage
times, built model counts, objective terms, solve status, objective/bound/gap and heap estimate. CP-SAT properties in
each configuration are applied for that run and restored afterwards; the checked-in matrix leaves the properties at
their defaults, keeping solver-log output off stdout. Infeasible and invalid cases get explicit CSV status rows, so one
case does not discard the remainder of the matrix. The bench-profile process exits after writing the matrix.

From `02-wams-core` after the owner builds the Plan reactor:

```powershell
cd 08-plan-core
mvn -f ..\pom.xml -pl 10-starter-test\80-plan-management\04-plan-service -am package -DskipTests
$jar = Get-ChildItem ..\10-starter-test\80-plan-management\04-plan-service\target\plan-management-service-*.jar |
    Select-Object -First 1
java -Dspring.profiles.active=bench -jar $jar.FullName
```

Run the jar with `08-plan-core` as the working directory: the fixture paths in `bench.yml` are relative to that
directory.
The profile disables the web server and auto-started Kafka/Camel consumers. It still uses the host's normal Spring
configuration and infrastructure dependencies, so configure the same PostgreSQL/Cassandra/Kafka settings required by
the Plan host. For a clean baseline, move or remove the previous CSV output before starting the runner. Do not compare
runs across different JVM, OR-Tools, hardware, or solver-property versions without recording those differences.

## Input corpus

The checked-in cases are **synthetic, sanitized fixtures**, not Pilot exports. A live Pilot `GET /{id}/request` export
was not available to this workspace. The fixture checksums below are SHA-256 over the exact JSON files (commit-less
input identity). Replace or supplement these cases with approved anonymized Pilot requests before treating them as a
production workload baseline.

| File | Scenario | SHA-256 |
|---|---|---|
| `examples/bench/small.json` | Small, broad candidate choice | `317bbabc9738cd02ab7ccf6b9e50954c57a54d880f71cdc5d543aa21cc8de7ad` |
| `examples/bench/medium.json` | Medium synthetic school timetable | `cab3f412a42bc6992931fa907f19396055b87948f23b32dc429d8579ea64aa01` |
| `examples/bench/large.json` | Larger assignment matrix | `23d21a107f30627eee5d871327d3dde5f692edc400ce62347950c4f94f95f783` |
| `examples/bench/tight.json` | Capacity tight to task/slot count | `820ad188bc253b02c34e098bb7fd9f85c4452abc7a357908f022af28e60cc240` |
| `examples/bench/availability-heavy.json` | Narrow per-task slot availability | `a3decc2cd16b1313f848ae98a2fea90ef453c197e75be6b42a1835c9ced92c2c` |
| `examples/bench/multi-objective.json` | Resource cost, slot cost, and optional-task priority objectives | `d516973d236de49b72bdad9e265ce5da55e88fc5d1397f59b413b6a12891a638` |
| `examples/bench/school-m.json` | Scaled synthetic school, 288 tasks / 24 resources / 35 slots, with class no-overlap | `047a35a836cea4d76bf6e1ce79adea72f717e7368b0ce00b447878e5f797ef1c` |
| `examples/bench/school-m-nc.json` | Same school size without no-overlap for Timefold compatibility | `3e0539f788739e8bd72399879d42ef724c7044b3703d56650b4da10c5274296d` |
| `examples/bench/school-l.json` | Scaled synthetic school, 960 tasks / 80 resources / 35 slots, with class no-overlap | `f1d51267e5a6b93885e942cc440586e91eaf02a618a9027efcfa34e81dfb0992` |
| `examples/bench/school-l-nc.json` | Same school size without no-overlap for Timefold compatibility | `cc4815d17555b25f4c2b220e59cce00a11fe5433196151160a6b339e2c172b82` |
| `examples/bench/school-xl.json` | Scaled synthetic school, 2,880 tasks / 240 resources / 35 slots; candidate-limit guard case | `b90a9dcc6d5e9a0e10206873a3cec925302644deecfddc021463fb0746b7189f` |
| `examples/bench/school-xl-nc.json` | Same XL size without no-overlap; candidate-limit guard case | `d4e4e6af6b9147c9fd524ba0258d80d7928e970a859619e605ed5342072dba83` |

`generate-school.js` deterministically creates the six scaled fixtures. The current matrix has 12 inputs and four
configurations with per-engine skip filters: **108 rows are planned** at three repeats. This is not a recorded run.
The XL requests have an estimated 2,568,360 task/resource/slot candidates, above the default 500,000 candidate limit;
they intentionally exercise the request-size guard rather than measuring solver performance. The L and M fixtures are
estimated at 285,240 and 25,767 candidates respectively; only a measured CSV can confirm actual stage/model sizes.

## Baseline status

| Input/configuration | Run date | Repeats | Median total ms | Median presolve ms | Vars / constraints / intervals / terms | Status |
|---|---|---:|---:|---:|---|---|
| Current benchmark run(s) | 2026-12-01 | Owner confirmed accepted | Not copied into this checkout | Not copied into this checkout | Not copied into this checkout | Owner reports benchmark is all OK |

The owner confirmed on 2026-12-01 that the benchmark results are all OK. The raw CSV and runtime metadata are not
present in this checkout, so this record acknowledges acceptance without inventing row counts, medians, or solver
settings. Copy the accepted CSV and record JVM, OR-Tools, hardware, and exact matrix revision when those artifacts are
available; until then the outcome is owner-confirmed, not independently reproducible from this repository.

Previously reported observations (before the owner-confirmed accepted run) were:

| Case | Model size | First run: CP-SAT (1 / 4 / 8 workers) | First run: Timefold |
|---|---:|---:|---:|
| small | 21 vars | 5 / 8 / 9 ms | 30 s per run |
| medium | 52 vars | 8 / 12 / 12 ms | 30 s per run |
| large | 161 vars | about 108 / 228 / 346–487 ms | 30 s per run |
| tight, availability-heavy, multi-objective | 161 vars or fewer | 4–13 ms | 2–7 ms |

The first run's CP-SAT requests stopped at the first feasible solution, so their FEASIBLE status and gap 1.0 measured
time to first solution rather than optimization quality. The owner reported a second run with CP-SAT proving optimality:
small reached objective 100; large reached objective/bound 1200 in about 61–84 ms at one worker and 95–120 ms at four
or eight workers. Timefold reported the matching internal scores (-100/-1200), but still consumed the full 30-second
budget. Those earlier results were provisional: the second run reported no real objective terms for `multi-objective.json`,
and the six-entity Timefold run logged early construction-heuristic termination with only four entities assigned.
They are retained as history and are not a substitute for the accepted run's missing raw CSV.

The fixture in this checkout now uses typed resource costs, task priorities, and slot costs. Its observed zero-term
run therefore needs to be reproduced against the exact fixture and working directory before accepting the repair; the
checksum below identifies the current source file, not the earlier run.

The repeat-1 cold-start cost (about 3.3 s versus about 5 ms on later small runs) should be excluded from steady-state
comparisons or reported separately. Presolve timings are quantized and coarse. The `heap_mb` value is an absolute
used-heap snapshot, not per-run allocation; `queue_wait_ms` and `persist_ms` are empty because this runner calls
`PlanningService` directly and bypasses `JobProcessor`. Timefold now checks `ScoreAnalysis.isSolutionInitialized()`
and separately rejects any unassigned required task. Optional tasks may legitimately be unassigned, so check the
fixture's `required` flags before interpreting “four of six entities assigned” as an invalid result.

The six fixtures from the first report remain tiny (at most 161 variables); the newly checked-in M/L/XL school requests
increase synthetic scale but are not Pilot exports and have not yet been measured. A production workload baseline
still requires approved anonymized Pilot requests and a fresh CSV plus runtime metadata. `docs/audit/build-status.md`
remains the authoritative record for module builds and host smoke tests.
