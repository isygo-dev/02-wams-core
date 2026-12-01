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
| `examples/bench/multi-objective.json` | Resource cost and task-priority objectives | `a736a964cf57eee2715016809512cd56d427d29854963e31420ba3640c0ea457` |

## Baseline status

| Input/configuration | Run date | Repeats | Median total ms | Median presolve ms | Vars / constraints / intervals / terms | Status |
|---|---|---:|---:|---:|---|---|
| All current synthetic cases | 2026-12-01 | 3 per config × 4 configs (72 rows) | Not available here | Not available here | Not available here | Runner completed successfully; provisional smoke only |

The owner reported that the first run exited 0 in about 4m40s and produced all 72 rows. Stage timing, model-size, and
heap columns were populated. The CSV itself and JVM, OR-Tools, and hardware metadata were not available in this
checkout, so row-level medians are intentionally not reproduced here.

The reported observations are useful for validating the runner, but **do not constitute an optimization baseline**:

| Case | Model size | CP-SAT (1 / 4 / 8 workers) | Timefold |
|---|---:|---:|---:|
| small | 21 vars | 5 / 8 / 9 ms | 30 s per run |
| medium | 52 vars | 8 / 12 / 12 ms | 30 s per run |
| large | 161 vars | about 108 / 228 / 346–487 ms | 30 s per run |
| tight, availability-heavy, multi-objective | 161 vars or fewer | 4–13 ms | 2–7 ms |

The CP-SAT requests stopped at the first feasible solution, so their FEASIBLE status and gap 1.0 measure time to first
solution rather than optimization quality. The original multi-objective fixture populated opaque `attributes` instead
of the typed `costPerTick` and `priority` fields, so the reported zero objective terms and empty objective value are
expected. Both the benchmark configuration and fixture have since been corrected; rerun before publishing a baseline.

The repeat-1 cold-start cost (about 3.3 s versus about 5 ms on later small runs) should be excluded from steady-state
comparisons or reported separately. Presolve timings are quantized and coarse. The `heap_mb` value is an absolute
used-heap snapshot, not per-run allocation; `queue_wait_ms` and `persist_ms` are empty because this runner calls
`PlanningService` directly and bypasses `JobProcessor`. Timefold's warning about an incompletely initialized solution
is now guarded: a result with an unassigned required task returns `UNKNOWN`, not `FEASIBLE`.

All current inputs remain tiny synthetic fixtures (at most 161 variables). A production workload baseline still
requires approved anonymized Pilot requests and the raw CSV plus runtime metadata. `docs/audit/build-status.md`
remains the authoritative record for module builds and host smoke tests.
