package eu.isygoit.dto.response;

import eu.isygoit.util.CollectionCopies;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Timing and statistics of a solve. The time fields are excluded from determinism comparisons.
 *
 * @param durationMillis            total wall time of the solve call (build + solve + post)
 * @param buildMillis               index and model construction
 * @param solveMillis               inside CpSolver.solve / Timefold solve
 * @param timeToFirstSolutionMillis from solve start; null if no solution was found
 * @param workersUsed               number of workers used
 * @param model                     model size, may be null
 * @param search                    search statistics, may be null
 * @param tiers                     per-tier values, ascending tier
 * @param stagesMillis              elapsed wall time by pipeline stage
 * @param presolveMillis            CP-SAT presolve duration, when available
 * @param usedHeapMb                approximate heap in use when metrics were captured
 * @param objectiveTerms            objective terms in the built model, when available
 */
public record Metrics(
        long durationMillis,
        long buildMillis,
        long solveMillis,
        Long timeToFirstSolutionMillis,
        int workersUsed,
        ModelStats model,
        SearchStats search,
        List<TierValue> tiers,
        Map<String, Long> stagesMillis,
        Long presolveMillis,
        Long usedHeapMb,
        Long objectiveTerms) {

    public Metrics {
        if (durationMillis < 0 || buildMillis < 0 || solveMillis < 0 || workersUsed < 0) {
            throw new IllegalArgumentException("Metrics must not be negative");
        }
        if ((presolveMillis != null && presolveMillis < 0)
                || (usedHeapMb != null && usedHeapMb < 0)
                || (objectiveTerms != null && objectiveTerms < 0)) {
            throw new IllegalArgumentException("Optional metrics must not be negative");
        }
        tiers = CollectionCopies.list(tiers);
        stagesMillis = stagesMillis == null ? Map.of()
                : Collections.unmodifiableMap(new TreeMap<>(stagesMillis));
        if (stagesMillis.values().stream().anyMatch(value -> value == null || value < 0)) {
            throw new IllegalArgumentException("Stage durations must not be negative");
        }
    }

    /**
     * Backward-compatible constructor for callers that provide the original metrics fields.
     */
    public Metrics(long durationMillis, long buildMillis, long solveMillis, Long timeToFirstSolutionMillis,
                   int workersUsed, ModelStats model, SearchStats search, List<TierValue> tiers) {
        this(durationMillis, buildMillis, solveMillis, timeToFirstSolutionMillis, workersUsed, model, search, tiers,
                Map.of(), null, null, null);
    }

    /**
     * Returns this metric record with pipeline-level observability fields.
     */
    public Metrics withObservability(Map<String, Long> stagesMillis, Long presolveMillis, Long usedHeapMb,
                                     Long objectiveTerms) {
        return new Metrics(durationMillis, buildMillis, solveMillis, timeToFirstSolutionMillis, workersUsed, model,
                search, tiers, stagesMillis, presolveMillis, usedHeapMb, objectiveTerms);
    }
}
