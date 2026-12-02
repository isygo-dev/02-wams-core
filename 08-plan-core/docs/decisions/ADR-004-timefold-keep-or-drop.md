# ADR-004: Keep Timefold, but do not select it automatically yet

- **Status:** Provisional

## Context

Plan Core exposes CP-SAT as its reference engine and Timefold as a capability-limited alternative. The recorded
2026-12-02 synthetic benchmark matrix, raw CSV, configuration, and runtime metadata are available in
`docs/optimization/benchmarks.md` and `docs/optimization/results/benchmarks-20261202.csv`. CP-SAT reached the same
reported objectives as Timefold on the comparable objective-bearing small, medium, and large fixtures in under
150 ms, while Timefold used essentially the full 30-second budget. The scaled `-nc` cases are not directly
comparable because CP-SAT skipped those inputs, and the synthetic matrix does not establish a Timefold-winning
production workload band.

## Decision

- Keep Timefold available for explicit `solverOptions.engine=timefold` requests and the existing opt-in CP-SAT fallback.
- Support `solverOptions.engine=auto`, but resolve it to CP-SAT until a measured, reproducible workload band justifies
  another engine.
- Include the actual engine and selection reason in `SolveResult` and in the per-job metrics log.
- Preserve capability validation after selection; an explicit engine that cannot satisfy the request is rejected rather
  than silently switched.
- Do not add a routing implementation; document its future SPI extension point only.

## Consequences

AUTO is deterministic and does not change current default behavior. The available synthetic evidence supports keeping
CP-SAT as the default, but does not claim that it is faster for every workload. Reconsider automatic Timefold
selection only when a representative, comparable workload demonstrates a repeatable winning band; retain the raw
results, exact configuration, runtime versions, and host details with that comparison.
