package eu.isygoit.solver.family;

import eu.isygoit.dto.request.Constraint;
import eu.isygoit.dto.request.PlanningProblem;
import eu.isygoit.dto.request.params.MinWeeklyRestParams;
import eu.isygoit.enums.IEnumEnforcement;
import eu.isygoit.solver.family.FamilyKit.Sink;
import eu.isygoit.solver.family.FamilyKit.Solution;
import eu.isygoit.solver.family.FamilyKit.Validation;
import eu.isygoit.solver.family.FamilyKit.View;
import eu.isygoit.solver.spi.ModelCost;
import eu.isygoit.solver.spi.ScopeKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static eu.isygoit.solver.family.FamilyKit.map;
import static org.junit.jupiter.api.Assertions.*;

class MinWeeklyRestFamilyTest {

    private final MinWeeklyRestFamily family = new MinWeeklyRestFamily();

    private Constraint constraint(int minRestTicks) {
        return FamilyKit.hard("c", "min_weekly_rest", map("minRestTicks", minRestTicks));
    }

    private PlanningProblem problem(Constraint constraint) {
        List<eu.isygoit.dto.request.Task> tasks = new ArrayList<>();
        for (int day = 0; day < 7; day++) {
            tasks.add(FamilyKit.task("d" + day, 8));
        }
        return FamilyKit.problem(FamilyKit.horizon(168, 3600), "UTC",
                List.of(FamilyKit.resource("ana", 1)), tasks, List.of(constraint));
    }

    private Sink check(int minRestTicks, int... workedDays) {
        Constraint constraint = constraint(minRestTicks);
        PlanningProblem problem = problem(constraint);
        View view = View.of(problem).allCandidates();
        Solution solution = new Solution(view);
        for (int day : workedDays) {
            solution.assign("d" + day, day * 24 + 8, day * 24 + 16, "ana");
        }
        return FamilyKit.run(family, problem, view, solution, constraint);
    }

    @Test
    void identityAndHardSupport() {
        assertEquals("min_weekly_rest", family.type());
        assertEquals(MinWeeklyRestParams.class, family.paramsType());
        assertEquals(ScopeKind.RESOURCES, family.scopeKind());
        assertEquals(java.util.Set.of(IEnumEnforcement.Types.STRICTLY_REQUIRED), family.supportedEnforcements());
        assertEquals("plan.constraint.min_weekly_rest.description", family.descriptionKey());
    }

    @Test
    void validatesPositiveRestDuration() {
        Constraint valid = constraint(24);
        Validation accepted = new Validation(fixedView(valid));
        family.validate(accepted, valid, FamilyKit.bind(family, valid));
        assertTrue(accepted.errors.isEmpty());

        Constraint invalid = constraint(0);
        Validation rejected = new Validation(fixedView(invalid));
        family.validate(rejected, invalid, FamilyKit.bind(family, invalid));
        assertTrue(rejected.hasError("PARAMS_INVALID"));
    }

    @Test
    void checkerFindsAWeekWithoutAContinuousRestWindow() {
        assertEquals(1, check(24, 0, 1, 2, 3, 4, 5, 6).count());
        assertEquals(0, check(24, 0, 1).count());
    }

    @Test
    void estimateIsZeroForAWeekWithNoReachableTasks() {
        Constraint constraint = constraint(24);
        PlanningProblem problem = problem(constraint);
        assertEquals(ModelCost.ZERO, family.estimate(View.of(problem), constraint,
                FamilyKit.bind(family, constraint)));
    }

    private View fixedView(Constraint constraint) {
        View view = View.of(problem(constraint)).allCandidates();
        for (int day = 0; day < 7; day++) {
            view.pinned("d" + day, day * 24 + 8);
        }
        return view;
    }

    @Test
    void validatesParamsWithTheLightIndexUsedBeforeTheCandidateIndexExists() {
        Constraint constraint = constraint(24);
        PlanningProblem problem = problem(constraint);
        eu.isygoit.solver.spi.ValidationContext ctx = org.mockito.Mockito.mock(eu.isygoit.solver.spi.ValidationContext.class);
        org.mockito.Mockito.when(ctx.problem()).thenReturn(problem);
        org.mockito.Mockito.when(ctx.index()).thenReturn(
                new eu.isygoit.solver.index.LightIndexView(problem, new eu.isygoit.config.PlanLimitsProperties()));

        assertDoesNotThrow(() -> family.validate(ctx, constraint, FamilyKit.bind(family, constraint)));

        org.mockito.Mockito.verify(ctx, org.mockito.Mockito.never())
                .error(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any());
    }
}
