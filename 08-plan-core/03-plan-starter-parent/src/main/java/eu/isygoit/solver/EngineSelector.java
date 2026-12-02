package eu.isygoit.solver;

import eu.isygoit.dto.request.SolverOptions;

/**
 * Resolves the request's engine policy before capability validation and compilation.
 * Until a benchmark-backed Timefold size band is available, AUTO deliberately selects the reference CP-SAT engine.
 */
public final class EngineSelector {

    private EngineSelector() {
    }

    public static Selection select(String requestedEngine, SolverRegistry registry) {
        String normalized = SolverOptions.normalizeEngine(requestedEngine);
        if (SolverOptions.ENGINE_AUTO.equals(normalized)) {
            SolverEngine engine = registry.get(SolverOptions.ENGINE_CP_SAT);
            return new Selection(engine.name(),
                    "AUTO selected the reference CP-SAT engine; no benchmark-backed alternative selection rule is configured.");
        }

        SolverEngine engine = registry.get(normalized);
        String reason = requestedEngine == null || requestedEngine.isBlank()
                ? "The default CP-SAT engine was selected."
                : "The requested engine '" + engine.name() + "' was selected.";
        return new Selection(engine.name(), reason);
    }

    public record Selection(String engineId, String reason) {
    }
}
