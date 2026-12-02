package eu.isygoit.solver.cpsat;

import com.google.ortools.Loader;
import com.google.ortools.sat.CpSolver;
import eu.isygoit.config.PlanLimitsProperties;
import eu.isygoit.dto.request.SolverOptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A request gap of {@code 0} means "use the deployment default", so the status logic must read the EFFECTIVE gap.
 */
class CpSatEffectiveGapTest {

    @BeforeAll
    static void loadNative() {
        Loader.loadNativeLibraries();
    }

    private static SolverOptions options(SolverOptions.SolverProfile profile, double gap) {
        return new SolverOptions(SolverOptions.ENGINE_CP_SAT, 10, 1, 0L, false, null, false, null, gap,
                null, null, null, true, false, SolverOptions.FeasibilityMode.FORCE_OPTIMIZE, 0, profile);
    }

    @Test
    void zeroRequestGapResolvesToTheDeploymentDefaultForBalanced() {
        CpSatProperties properties = new CpSatProperties();
        assertEquals(properties.getDefaultRelativeGap(),
                CpSatParameters.effectiveGap(options(SolverOptions.SolverProfile.BALANCED, 0.0d), properties, 0.0d));
    }

    @Test
    void optimalQualityIsExactAndExplicitGapWins() {
        CpSatProperties properties = new CpSatProperties();
        assertEquals(0.0d, CpSatParameters.effectiveGap(
                options(SolverOptions.SolverProfile.OPTIMAL_QUALITY, 0.0d), properties, 0.0d));
        assertEquals(0.05d, CpSatParameters.effectiveGap(
                options(SolverOptions.SolverProfile.BALANCED, 0.05d), properties, 0.05d));
    }

    @Test
    void exactAttemptNeverInheritsTheDefaultGap() {
        SolverOptions options = options(SolverOptions.SolverProfile.BALANCED, 0.0d);
        CpSolver solver = new CpSolver();
        CpSatParameters.apply(solver, options, new CpSatProperties(), new PlanLimitsProperties(),
                10_000L, false, 0.01d, true, true);
        assertEquals(0.0d, solver.getParameters().getRelativeGapLimit());
        CpSolver inexact = new CpSolver();
        CpSatParameters.apply(inexact, options, new CpSatProperties(), new PlanLimitsProperties(),
                10_000L, false, 0.01d, true, false);
        assertTrue(inexact.getParameters().getRelativeGapLimit() > 0.0d);
    }
}
