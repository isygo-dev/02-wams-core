# Optimization benchmark baseline

## Running

The `bench` profile runs `BenchmarkRunner` directly against `PlanningService`; it does not submit jobs through Kafka.
The runner reads the case/configuration matrix from the host's `bench.yml`, runs six configurations with three
deterministic repeats per input/configuration, and appends rows to `build/benchmarks.csv` by default. It records engine,
solver profile, stage times, surviving candidates, Boolean/integer variable counts, other model counts, objective
terms, first-solution time, solution/branch/conflict counts, presolved sizes, solve status, objective/bound/gap and
heap estimate.
CP-SAT properties in each configuration are applied for that run and restored afterwards; each matrix case explicitly
sets `logSearchProgress=false` while bounded callback capture remains enabled for model/presolve metrics. Infeasible and
invalid cases get explicit CSV status rows, so one case does not discard
the remainder of the matrix. The bench-profile process exits after writing the matrix.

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
the Plan host. The runner rejects an existing CSV whose header differs from the current schema; move or remove prior
output before starting a new schema's run. Do not compare
runs across different JVM, OR-Tools, hardware, or solver-property versions without recording those differences.

## Input corpus

The checked-in cases are **synthetic, sanitized fixtures**, not Pilot exports. A live Pilot `GET /{id}/request` export
was not available to this workspace. The fixture checksums below are SHA-256 over the exact JSON files (commit-less
input identity). Replace or supplement these cases with approved anonymized Pilot requests before treating them as a
production workload baseline.

| File                                     | Scenario                                                                                 | SHA-256                                                            |
|------------------------------------------|------------------------------------------------------------------------------------------|--------------------------------------------------------------------|
| `examples/bench/small.json`              | Small, broad candidate choice                                                            | `317bbabc9738cd02ab7ccf6b9e50954c57a54d880f71cdc5d543aa21cc8de7ad` |
| `examples/bench/medium.json`             | Medium synthetic school timetable                                                        | `cab3f412a42bc6992931fa907f19396055b87948f23b32dc429d8579ea64aa01` |
| `examples/bench/large.json`              | Larger assignment matrix                                                                 | `23d21a107f30627eee5d871327d3dde5f692edc400ce62347950c4f94f95f783` |
| `examples/bench/tight.json`              | Capacity tight to task/slot count                                                        | `820ad188bc253b02c34e098bb7fd9f85c4452abc7a357908f022af28e60cc240` |
| `examples/bench/availability-heavy.json` | Narrow per-task slot availability                                                        | `a3decc2cd16b1313f848ae98a2fea90ef453c197e75be6b42a1835c9ced92c2c` |
| `examples/bench/multi-objective.json`    | Resource cost, slot cost, and optional-task priority objectives                          | `d516973d236de49b72bdad9e265ce5da55e88fc5d1397f59b413b6a12891a638` |
| `examples/bench/school-m.json`           | Scaled synthetic school, 288 tasks / 24 resources / 35 slots, with class no-overlap      | `047a35a836cea4d76bf6e1ce79adea72f717e7368b0ce00b447878e5f797ef1c` |
| `examples/bench/school-m-nc.json`        | Same school size without no-overlap for Timefold compatibility                           | `3e0539f788739e8bd72399879d42ef724c7044b3703d56650b4da10c5274296d` |
| `examples/bench/school-l.json`           | Scaled synthetic school, 960 tasks / 80 resources / 35 slots, with class no-overlap      | `f1d51267e5a6b93885e942cc440586e91eaf02a618a9027efcfa34e81dfb0992` |
| `examples/bench/school-l-nc.json`        | Same school size without no-overlap for Timefold compatibility                           | `cc4815d17555b25f4c2b220e59cce00a11fe5433196151160a6b339e2c172b82` |
| `examples/bench/school-xl.json`          | Scaled synthetic school, 2,880 tasks / 240 resources / 35 slots; large-model search case | `b90a9dcc6d5e9a0e10206873a3cec925302644deecfddc021463fb0746b7189f` |
| `examples/bench/school-xl-nc.json`       | Same XL size without class no-overlap for Timefold compatibility                         | `d4e4e6af6b9147c9fd524ba0258d80d7928e970a859619e605ed5342072dba83` |

`generate-school.js` deterministically creates the six scaled fixtures. The current matrix has 12 inputs, four
full-corpus configurations, and two additional CP-SAT profile configurations limited to `small`, `medium`, and
`large`: **126 rows are planned** at three repeats.
The XL requests have an estimated 2,568,360 task/resource/slot combinations, above the default 500,000 candidate
limit. That estimate is not the same quantity as `CandidateIndex.candidateCount`: the recorded run built and searched
the XL models, so those rows did not exercise the candidate guard. The L and M estimates are 285,240 and 25,767
combinations respectively; the expanded CSV now records actual surviving candidates for future runs.

## Recorded baseline

The completed run on 2026-12-02 executed all **126 rows** (three repeats per eligible input/configuration), with no
`ERROR` or `INFEASIBLE` rows. The raw results are preserved in
[benchmarks-20261202.csv](results/benchmarks-20261202.csv), SHA-256
`ca6b85b4e7c30eb5694d2cb15fed78c013aa2192e3bf3d6ac6f2bd67293c0ced`. The exact matrix used for that run has
SHA-256 `b875cedccfb71d42c5da82562f6a1234c7442c36c5208a6b63a1f1b576ffa296`; the source revision was
`d9bd88bff63a755ac54f2fb7d29be9b84f80fbf8` with a dirty worktree. Runtime: Windows, Microsoft OpenJDK 17.0.18,
Spring Boot 3.5.16, OR-Tools 9.15.6755, Timefold 1.28.0, Intel Core Ultra 7 255H (16 cores), 30.9 GB RAM.
The process ran from approximately 09:16 to 09:41 local time with a 30-second solver limit and three repeats.

The captured output included native CP-SAT progress lines during this run. The checked-in matrix now explicitly
overrides `logSearchProgress=false` for future runs while retaining bounded callback capture; this override was added
after the recorded run, so repeat the matrix before comparing against a silent-logging baseline.

Median total times (milliseconds) for the shared synthetic cases:

| Input              | CP-SAT BALANCED w1 / w4 / w8 (status) | Timefold w1 (status, reported objective) |
|--------------------|---------------------------------------|------------------------------------------|
| small              | 10 / 15 / 15 (OPTIMAL)                | 30,008 (FEASIBLE, 100)                   |
| medium             | 41 / 63 / 69 (OPTIMAL)                | 30,006 (FEASIBLE, 300)                   |
| large              | 48 / 145 / 123 (OPTIMAL)              | 30,004 (FEASIBLE, 1,200)                 |
| tight              | 10 / 12 / 13 (OPTIMAL)                | 6 (FEASIBLE, no objective)               |
| availability-heavy | 6 / 12 / 10 (OPTIMAL)                 | 6 (FEASIBLE, no objective)               |
| multi-objective    | 16 / 42 / 39 (OPTIMAL)                | 30,005 (FEASIBLE, 900)                   |

On the three objective-bearing small/medium/large cases, CP-SAT reached the same reported objective in under 150 ms;
Timefold used essentially the full 30-second budget. The FAST_FEASIBLE / OPTIMAL_QUALITY profile sweep had medians
of 14 / 16 ms (small, objectives 100 / 100), 39 / 78 ms (medium, FEASIBLE objectives varied from 300 to 700 /
OPTIMAL 300), and 52 / 152 ms (large, objectives 1,200 / 1,200). This supports retaining CP-SAT as the default and
does not establish an automatic Timefold size band.

For the scaled school inputs, CP-SAT w4/w8 proved the M case objective 51,840 within the 30-second search budget;
w1 returned FEASIBLE with objectives varying from 54,640 to 59,480. The L (960 tasks) and XL (2,880 tasks) CP-SAT
cases returned UNKNOWN under the same budget. Timefold's M/L/XL `-nc` cases returned FEASIBLE at about 30 seconds,
but the CP-SAT configurations skipped those no-overlap-free variants, so these rows do not establish a comparative
Timefold win.

All 99 CP-SAT rows recorded model counts and objective-term counts. A presolve duration was available in 81 rows;
the 18 L/XL rows had a presolve-start marker but no parsed search-start marker before the solve budget ended, so
`cp_presolve_ms` remains null rather than inferring a duration. Timefold's 27 rows have no `objectiveTerms` metric.
These limitations are retained explicitly in the CSV.

The owner-confirmed 2026-12-01 run remains historical; its raw CSV and runtime metadata were not copied into this
checkout. The 2026-12-02 run above is the independently recorded result for the 12-input matrix and profile sweep.

Previously reported observations (before the owner-confirmed accepted run) were:

| Case                                       |        Model size | First run: CP-SAT (1 / 4 / 8 workers) | First run: Timefold |
|--------------------------------------------|------------------:|--------------------------------------:|--------------------:|
| small                                      |           21 vars |                          5 / 8 / 9 ms |        30 s per run |
| medium                                     |           52 vars |                        8 / 12 / 12 ms |        30 s per run |
| large                                      |          161 vars |          about 108 / 228 / 346–487 ms |        30 s per run |
| tight, availability-heavy, multi-objective | 161 vars or fewer |                               4–13 ms |              2–7 ms |

The first run's CP-SAT requests stopped at the first feasible solution, so their FEASIBLE status and gap 1.0 measured
time to first solution rather than optimization quality. The owner reported a second run with CP-SAT proving optimality:
small reached objective 100; large reached objective/bound 1200 in about 61–84 ms at one worker and 95–120 ms at four
or eight workers. Timefold reported the matching internal scores (-100/-1200), but still consumed the full 30-second
budget. Those earlier results were provisional: the second run reported no real objective terms for
`multi-objective.json`,
and the six-entity Timefold run logged early construction-heuristic termination with only four entities assigned.
They are retained as history and are not a substitute for the accepted run's missing raw CSV.

The fixture in this checkout now uses typed resource costs, task priorities, and slot costs. Its observed zero-term
run therefore needs to be reproduced against the exact fixture and working directory before accepting the repair; the
checksum below identifies the current source file, not the earlier run.

The repeat-1 cold-start cost (about 3.3 s versus about 5 ms on later small runs) should be excluded from steady-state
comparisons or reported separately. Presolve timings are quantized and coarse. The `heap_mb` value is an absolute
used-heap snapshot, not per-run allocation. Since the runner bypasses `JobProcessor`, `queue_wait_ms` is only its
single-thread dispatcher hand-off latency and `persist_ms` is result-serialization time; neither measures production
queueing or a database write. Timefold now checks `ScoreAnalysis.isSolutionInitialized()` and separately rejects any
unassigned required task. Optional tasks may legitimately be unassigned, so check the fixture's `required` flags before
interpreting “four of six entities assigned” as an invalid result.

The six fixtures from the first report remain tiny (at most 161 variables); the measured M/L/XL school requests
increase synthetic scale but are not Pilot exports. A production workload baseline still requires approved
anonymized Pilot requests and a separate CSV plus runtime metadata. `docs/audit/build-status.md` remains the
authoritative record for module builds and host smoke tests.

## Engine comparison

The recorded common cases show CP-SAT reaching the same objectives as Timefold on small/medium/large fixtures in
milliseconds, while Timefold used the full 30-second budget. The M/L/XL `-nc` cases are not a direct comparison
because CP-SAT skipped those inputs. No workload band justifies automatic Timefold selection:
`solverOptions.engine=auto` therefore remains on reference `cp_sat`; `timefold` remains explicitly selectable, subject
to the same capability validation. See [ADR-004](../decisions/ADR-004-timefold-keep-or-drop.md) for the policy.

| Input shape                            | CP-SAT profile                  | Timefold                                        | Decision                                      |
|----------------------------------------|---------------------------------|-------------------------------------------------|-----------------------------------------------|
| Small/medium/large common fixtures     | OPTIMAL in 10–145 ms (w1/w4/w8) | FEASIBLE at about 30 s; same reported objective | Keep CP-SAT default                           |
| Tight and availability-heavy fixtures  | OPTIMAL in 6–13 ms              | FEASIBLE in 5–7 ms, no objective                | No meaningful Timefold advantage              |
| Scaled M/L/XL without class no-overlap | Not run by CP-SAT configs       | FEASIBLE at about 30 s                          | No apples-to-apples result; no automatic band |
