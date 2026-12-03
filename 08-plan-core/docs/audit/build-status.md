# Build and smoke status

Status: **scoped validation recorded 2026-12-02**. The Plan Core reactor passes its scoped test run, the CP-SAT
search-start regression test passes, and the Plan host packages through a focused reactor. The 126-row benchmark
completed and its raw CSV/runtime metadata are recorded. The authenticated Pilot request was accepted by the Plan
host but terminated as `UNKNOWN`; result retrieval and Kafka lifecycle acceptance remain incomplete. The Pilot reactor
compiles but its full test suite still has unrelated failures.

| Repository / module                                          | Build / test status                                                                                                  | Host / smoke status                                                                                                                                                                                                                                                                                    |
|--------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Plan `01-plan-jpa`                                           | Compiled in the scoped Plan reactor; no tests                                                                        | N/A                                                                                                                                                                                                                                                                                                    |
| Plan `02-plan-shared`                                        | Compiled and tested in the scoped Plan reactor                                                                       | N/A                                                                                                                                                                                                                                                                                                    |
| Plan `03-plan-starter-parent`                                | Passed: 779 tests, 0 failures, 0 errors, 5 skipped                                                                   | N/A                                                                                                                                                                                                                                                                                                    |
| Plan `04-plan-starter-ui`                                    | Not run                                                                                                              | N/A                                                                                                                                                                                                                                                                                                    |
| Plan host `04-plan-service`                                  | `package -DskipTests` passed in a temporary focused reactor; host tests were skipped                                 | Earlier unauthenticated smoke on port 40417 redirected to `/login`. Authenticated smoke on port 50417 validated the request and accepted job 44 (HTTP 202); after its 1,800 s budget it ended `FAILED/SOLVER_UNKNOWN`, without a result. Detail/result redirected to login; `/logs` returned HTTP 500. |
| Pilot `01-pilot-jpa`                                         | Compiled as a dependency in the Pilot reactor                                                                        | N/A                                                                                                                                                                                                                                                                                                    |
| Pilot `02-pilot-shared`                                      | Compiled as a dependency in the Pilot reactor                                                                        | N/A                                                                                                                                                                                                                                                                                                    |
| Pilot `03-pilot-starter-parent`                              | Compiled; full suite: 163 tests, 3 failures and 3 errors. The targeted P4 integration/factory suite passed 42 tests. | N/A                                                                                                                                                                                                                                                                                                    |
| Pilot `04-pilot-starter-ui`                                  | Not run                                                                                                              | N/A                                                                                                                                                                                                                                                                                                    |
| Pilot host `10-starter-test/03-edyra-pilot/01-pilot-service` | Not run                                                                                                              | Not started                                                                                                                                                                                                                                                                                            |

The scoped Plan Core command was:

```powershell
mvn -f D:\work\isygo\02-wams-core\08-plan-core\pom.xml -pl 03-plan-starter-parent -am test
```

It ran under Temurin JDK 17.0.18 because Oracle JDK 17.0.12 crashed in native OR-Tools code. The full Pilot test run's
remaining failures are outside the P4 changes: Dashboard stats (one assertion and missing Spring Boot test
configuration), MessageEmailService exception-type expectations, and two StudentEnrollment tests with a null
`AssignmentMapper`. Do not treat the passing targeted P4 tests as evidence that the full Pilot suite is green.

The host build succeeded by using a temporary focused reactor containing the Plan JPA, shared, starter, and host
modules;
the temporary POM was removed afterward. `BenchmarkRunner` therefore compiles with the host. An earlier host start
against the local config server reached Tomcat on port 40417 with Kafka/Camel listeners disabled; unauthenticated
health and submit calls redirected to `/login`. Startup also logged a Feign `UnknownHostException: key-service` while
registering the subscription, so the complete service dependency path remains blocked. A later authenticated smoke on
the already-running host at port 50417 returned valid dry-run validation and accepted a temporary copy of the supplied
Pilot request with a unique `clientRef` (the example file was not modified). Job 44 used `maxTimeSeconds=1800` and
ended `FAILED/SOLVER_UNKNOWN`; the status remained at the initial `BUILD` event (631 ms, zero solutions), and no
result was available. In CP-SAT, that `BUILD` event is emitted after model construction, while `SEARCH` progress was
previously emitted only from solution callbacks. Therefore the unchanged `BUILD` label indicates no incumbent/progress
callback, not a 30-minute model build. The search-start event is now emitted before each CP-SAT attempt, with focused
regression coverage. Result retrieval remains unverified because detail/result redirected to login and `/logs` returned
HTTP 500. A normal root-reactor
build remains blocked while Maven scans `00-wams-starter-ui/pom.xml`, where `com.storedobject.chart:so-charts:4.0.0` is
declared twice. That unrelated POM was not changed. A direct host build outside the reactor still cannot resolve the
workspace `plan-management-starter-parent` artifact because the local Maven cache rejects its path due to a filesystem
case-normalization mismatch and Central does not contain this workspace version. The 126-row benchmark completed with
no `ERROR`/`INFEASIBLE` rows; see `docs/optimization/benchmarks.md` and the preserved CSV for the measured outcome.
Authenticated validation and submit completed, but authenticated result retrieval and Kafka job-lifecycle smoke have
not completed.

The earlier 2026-12-01 benchmark was owner-confirmed, but its raw CSV and runtime metadata remain unavailable. A new
2026-12-02 run measured all 126 rows for the 12 synthetic cases, including the CP-SAT profile sweep. See
[benchmarks.md](../optimization/benchmarks.md) for exact matrix/runtime provenance and the raw CSV.

The source audit confirms that Engine v2 classes exist and the Plan host packages/starts. Neither fact establishes that
CP-SAT completes a persisted Kafka job. Before calling the deployment path validated, provide working authentication
and key-service resolution, then smoke `POST /api/v1/private/plan/job/submit`, `GET /{id}`, and `GET /{id}/result`.
