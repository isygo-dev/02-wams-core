package eu.isygoit.solver.cpsat;

import com.google.ortools.Loader;
import com.google.ortools.sat.CpSolver;
import com.google.ortools.sat.SatParameters;
import eu.isygoit.config.PlanLimitsProperties;
import eu.isygoit.dto.request.SolverOptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CpSatParametersProfileTest {

    @BeforeAll
    static void loadNativeLibraries() {
        Loader.loadNativeLibraries();
    }

    @Test
    void fastFeasibleProfileUsesFirstSolutionAndLightPresolve() {
        SatParameters.Builder parameters = apply(
                SolverOptions.SolverProfile.FAST_FEASIBLE, SolverOptions.FeasibilityMode.AUTO, 0.0d);

        assertTrue(parameters.getStopAfterFirstSolution());
        assertEquals(1, parameters.getCpModelProbingLevel());
        assertEquals(1, parameters.getSymmetryLevel());
        assertEquals(0, parameters.getLinearizationLevel());
    }

    @Test
    void optimalQualityProfileKeepsOptimizingAndAllowsExplicitGapOverride() {
        SatParameters.Builder parameters = apply(
                SolverOptions.SolverProfile.OPTIMAL_QUALITY, SolverOptions.FeasibilityMode.AUTO, 0.0d);

        assertFalse(parameters.getStopAfterFirstSolution());
        assertEquals(0.0d, parameters.getRelativeGapLimit());
        assertEquals(2, parameters.getLinearizationLevel());
        assertFalse(parameters.getUseLnsOnly());

        SatParameters.Builder overridden = apply(
                SolverOptions.SolverProfile.OPTIMAL_QUALITY,
                SolverOptions.FeasibilityMode.FORCE_OPTIMIZE,
                0.05d);
        assertEquals(0.05d, overridden.getRelativeGapLimit());
    }

    private static SatParameters.Builder apply(SolverOptions.SolverProfile profile,
                                               SolverOptions.FeasibilityMode feasibilityMode,
                                               double gapTolerance) {
        SolverOptions options = new SolverOptions(
                SolverOptions.ENGINE_CP_SAT, 10, 1, 0L, false, null, false, null, gapTolerance,
                null, null, null, true, false, feasibilityMode, 0, profile);
        CpSolver solver = new CpSolver();
        CpSatParameters.apply(solver, options, new CpSatProperties(), new PlanLimitsProperties(),
                10_000L, false, gapTolerance, true);
        return solver.getParameters();
    }
}
