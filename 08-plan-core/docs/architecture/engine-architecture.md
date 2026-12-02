# Solver engine architecture

## Current contract

`SolverEngine` consumes the engine-neutral `CompiledProblem` and `SolveContext`, declares `EngineCapabilities`, and
returns the shared `SolveResult` contract. `SolverRegistry` indexes engine beans by canonical id. `PlanningService`
resolves the request policy before capability validation and compilation, then always applies the same independent
`PlanningSolutionValidator` to a returned solution.

`solverOptions.engine` accepts `cp_sat`, `timefold`, and `auto` (the `cp-sat` and `cpsat` aliases normalize to
`cp_sat`). An explicit engine is never silently replaced. AUTO currently resolves to `cp_sat`; the result and job
metrics record the engine and the selection reason. Timefold remains available for explicit requests and the existing
opt-in fallback, but capability checks reject unsupported features, constraints, or objectives before solving.

Automatic selection is deliberately conservative until the raw accepted benchmark and runtime metadata are available.
Any future workload band must be backed by same-input, same-budget CP-SAT/Timefold comparisons of first feasible time,
objective by tier, hard violations, memory, and build time; encode the evidence in
`docs/optimization/benchmarks.md` and ADR-004 before changing the policy.

## Future routing extension point (design only)

A future routing engine can be added under `solver/routing` as another `SolverEngine` implementation with a
`ROUTING` capability. A routing use case should first define an engine-neutral travel model on `CompiledProblem`
(for example, vehicles/resources, depots, task locations, and a travel matrix) and validate it in the shared request
contract. The adapter can then translate that model into its routing library and normalize assignments, unplanned
tasks, objective values, and metrics back into the existing `SolveResult`.

No routing fields, engine dependency, or routing-specific school/business rule belongs in Plan Core until a real
consumer requires them.
