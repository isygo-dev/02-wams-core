# Plan Core contract versioning

Plan Core uses the shared `PlanningRequest` and `SolveResult` records as its engine-neutral wire contract. The accepted
request schema is identified by `PlanningMeta.version`; the current value is `2.0`. A solve response carries the same
contract version in `SolveResult.schemaVersion`.

Additive optional fields may be introduced without changing the schema version when old clients can safely ignore them.
Changes that alter field meaning, requiredness, units, enum semantics, or result interpretation require a new version and
an explicit compatibility or migration path. New readers may accept documented older versions; they must not silently
reinterpret an unsupported request version. A missing `schemaVersion` in a previously persisted result is treated as
the current response contract when deserialized, preserving readability of results written before the field was added.

The solver engines consume the same request contract and return the same response shape. Engine-specific capabilities
are advertised separately through `GET /api/v1/private/plan/job/capabilities`; a client must validate engine support
before relying on a constraint or objective family.

Named scenario lineage is tenant-scoped and associates jobs through `PlanJob.scenarioId`. `GET /compare` compares two
tenant-owned job results, while `POST /{id}/solve-again` creates a new job from the stored request, seeds it from a
completed result, and can freeze caller-supplied assignments. Its optional `profile` value is descriptive metadata
only; solver behavior is controlled by `SolverOptions`. The run profile is stored on the job row, and scenario creation
time is sourced from `AuditableEntity.createDate`.
