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
| `examples/bench/multi-objective.json` | Resource cost and task-priority objectives | `9860c2594fb9782dddc17c9cce68ccb8daa7989bfe0f4a3f54bf942e4e373a52` |

## Baseline status

| Input/configuration | Run date | Repeats | Median total ms | Median presolve ms | Vars / constraints / intervals / terms | Status |
|---|---|---:|---:|---:|---|---|
| All current synthetic cases | Not run | 3 per config × 4 configs | Pending | Pending | Pending | Blocked on owner-run Maven build and benchmark profile startup |

No measured performance baseline is claimed yet. `docs/audit/build-status.md` remains the authoritative build/smoke
record. After a successful run, calculate medians from the CSV and add JVM, OR-Tools, hardware, and configuration
details here before comparing optimizations.
