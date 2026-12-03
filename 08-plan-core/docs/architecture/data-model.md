# Plan Core data model

Plan Core exposes a generic scheduling/optimization contract. It does not define business concepts such as a school,
teacher, classroom, or timetable.

| Planning concept | Plan Core representation                                    |
|------------------|-------------------------------------------------------------|
| Planning request | `PlanningRequest`                                           |
| Activity         | `Task`                                                      |
| Assignment       | `Assignment` and `ResourceAssignment` in `PlanningSolution` |
| Scenario lineage | `PlanScenario` and the nullable `PlanJob.scenarioId`        |
| Solution         | `SolveResult`                                               |

`PlanJob` stores lifecycle and query metadata only. The request, result, and diagnostics JSON documents are held in the
one-to-one `PlanJobPayload` row, keyed by the job id and deleted with the job. The optional `profile` column is a
caller-defined label; it does not select or modify solver behavior.

`PlanScenario` is tenant-owned. Its `baseRequestHash` is a SHA-256 digest of canonical JSON for the supplied base
request, with map keys sorted and the
idempotency-only `meta.clientRef` excluded before serialization. A parent scenario must belong to the same tenant. The
inherited
`AuditableEntity.createDate`, populated by JPA auditing, is the scenario creation timestamp; there is no duplicate
creation-time field.

Every job and scenario operation is scoped to the tenant from the authenticated request context. A resource owned by a
different tenant is reported as not found. Scenario comparison likewise accepts only jobs and results belonging to the
current tenant.
