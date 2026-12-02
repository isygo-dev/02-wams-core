package eu.isygoit.dto.response;

import eu.isygoit.dto.request.PlanningMeta;
import eu.isygoit.enums.IEnumSolverStatus;
import eu.isygoit.util.CollectionCopies;

import java.util.List;

/**
 * Outcome of one solve. This is the shape persisted in the job result column and returned by
 * {@code GET /{id}/result}.
 * <ul>
 *   <li>OPTIMAL: proven optimal for every tier. FEASIBLE: a solution exists, time/gap limit reached.</li>
 *   <li>STOPPED_FEASIBLE: a stop was requested while an incumbent existed; the incumbent is returned.</li>
 *   <li>INFEASIBLE: proven (see {@link Diagnostics#core()}). UNKNOWN: nothing found, nothing proven.</li>
 * </ul>
 *
 * @param status                solver status
 * @param solution              null for INFEASIBLE / UNKNOWN (and STOPPED without incumbent)
 * @param relaxations           constraints dropped AND actually violated, with real impact
 * @param diagnostics           message, infeasibility core, warnings, details
 * @param metrics               timing and search statistics
 * @param schemaVersion         schema version of this result contract
 * @param engine                engine that produced the result, null when no engine ran
 * @param engineSelectionReason why the engine was selected
 */
public record SolveResult(
        IEnumSolverStatus.Types status,
        PlanningSolution solution,
        List<Relaxation> relaxations,
        Diagnostics diagnostics,
        Metrics metrics,
        String schemaVersion,
        String engine,
        String engineSelectionReason) {

    public SolveResult {
        relaxations = CollectionCopies.list(relaxations);
        schemaVersion = schemaVersion == null || schemaVersion.isBlank()
                ? PlanningMeta.SCHEMA_VERSION : schemaVersion;
    }

    /**
     * Source-compatible constructor for callers predating the explicit result schema version.
     */
    public SolveResult(IEnumSolverStatus.Types status, PlanningSolution solution, List<Relaxation> relaxations,
                       Diagnostics diagnostics, Metrics metrics) {
        this(status, solution, relaxations, diagnostics, metrics, PlanningMeta.SCHEMA_VERSION, null, null);
    }

    /**
     * Source-compatible constructor for callers that supply a schema version but predate engine selection metadata.
     */
    public SolveResult(IEnumSolverStatus.Types status, PlanningSolution solution, List<Relaxation> relaxations,
                       Diagnostics diagnostics, Metrics metrics, String schemaVersion) {
        this(status, solution, relaxations, diagnostics, metrics, schemaVersion, null, null);
    }

    public SolveResult withMetrics(Metrics updatedMetrics) {
        return new SolveResult(status, solution, relaxations, diagnostics, updatedMetrics, schemaVersion,
                engine, engineSelectionReason);
    }

    public SolveResult withDiagnostics(Diagnostics updatedDiagnostics) {
        return new SolveResult(status, solution, relaxations, updatedDiagnostics, metrics, schemaVersion,
                engine, engineSelectionReason);
    }

    public SolveResult withEngineSelection(String selectedEngine, String selectionReason) {
        return new SolveResult(status, solution, relaxations, diagnostics, metrics, schemaVersion,
                selectedEngine, selectionReason);
    }
}
