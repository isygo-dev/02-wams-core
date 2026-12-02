package eu.isygoit.solver;

import eu.isygoit.dto.request.SolverOptions;
import eu.isygoit.dto.response.SolveResult;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EngineSelectorTest {

    @Test
    void autoSelectsReferenceEngineUntilAnAlternativeHasBenchmarkEvidence() {
        SolverRegistry registry = new SolverRegistry(List.of(
                new StubEngine(SolverOptions.ENGINE_TIMEFOLD),
                new StubEngine(SolverOptions.ENGINE_CP_SAT)));

        EngineSelector.Selection selection = EngineSelector.select(SolverOptions.ENGINE_AUTO, registry);

        assertThat(selection.engineId()).isEqualTo(SolverOptions.ENGINE_CP_SAT);
        assertThat(selection.reason()).contains("reference CP-SAT");
    }

    private record StubEngine(String name) implements SolverEngine {
        @Override
        public EngineCapabilities capabilities() {
            return new EngineCapabilities(name, java.util.Set.of(), java.util.Map.of(), java.util.Set.of(), false);
        }

        @Override
        public SolveResult solve(CompiledProblem problem, SolveContext context) {
            return null;
        }
    }
}
