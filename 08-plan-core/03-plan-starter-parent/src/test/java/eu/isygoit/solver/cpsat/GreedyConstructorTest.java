package eu.isygoit.solver.cpsat;

import eu.isygoit.dto.request.PlanningProblem;
import eu.isygoit.dto.request.PrecedenceRef;
import eu.isygoit.dto.request.Resource;
import eu.isygoit.dto.request.Task;
import eu.isygoit.dto.response.SolveResult;
import eu.isygoit.enums.IEnumSolverStatus;
import eu.isygoit.solver.CompiledProblem;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static eu.isygoit.solver.cpsat.CpSatTestKit.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The engine-side greedy heuristic: its plan must respect the unary resources and the precedence edges (it is only a
 * hint, but a hint that clashes everywhere would be useless), and a model above the size threshold must still solve to the
 * same outcome with the hint enabled.
 */
class GreedyConstructorTest {

    @BeforeAll
    static void requireNatives() {
        Assumptions.assumeTrue(CpSatTestKit.nativesAvailable(), "OR-Tools natives not available");
    }

    private static PlanningProblem problem(int tasks, int resources, int horizon, boolean chain) {
        List<Resource> pool = new ArrayList<>();
        for (int i = 1; i <= resources; i++) {
            pool.add(resource("R" + i, 1));
        }
        List<Task> list = new ArrayList<>();
        for (int i = 0; i < tasks; i++) {
            List<PrecedenceRef> predecessors = chain && i > 0 && i % 10 != 0
                    ? List.of(new PrecedenceRef("T" + (i - 1), PrecedenceRef.Type.FINISH_START, 0, null, null))
                    : List.of();
            list.add(task("T" + i, 5, true, null, List.of(any(1)), predecessors));
        }
        return CpSatTestKit.problem(horizon, List.of(), List.of(), pool, list, options(10, 1, true), null);
    }

    @Test
    void placesEveryTaskWithoutClashingOnAUnaryResource() {
        CompiledProblem compiled = CpSatTestKit.compile(problem(120, 12, 200, false), List.of(), List.of());

        GreedyConstructor.Plan plan = new GreedyConstructor(compiled.index(), List.of(), 5_000L).run();

        assertEquals(120, plan.placed());
        int n = compiled.index().taskCount();
        for (int a = 0; a < n; a++) {
            for (int b = a + 1; b < n; b++) {
                int ra = compiled.index().candResource[plan.chosen()[a][0]];
                int rb = compiled.index().candResource[plan.chosen()[b][0]];
                if (ra == rb) {
                    assertTrue(plan.start()[a] + 5 <= plan.start()[b] || plan.start()[b] + 5 <= plan.start()[a],
                            "tasks " + a + " and " + b + " overlap on resource " + ra);
                }
            }
        }
    }

    @Test
    void honoursFinishStartPrecedence() {
        CompiledProblem compiled = CpSatTestKit.compile(problem(30, 4, 200, true), List.of(), List.of());

        GreedyConstructor.Plan plan = new GreedyConstructor(compiled.index(), List.of(), 5_000L).run();

        assertEquals(30, plan.placed());
        for (int i = 1; i < 30; i++) {
            if (i % 10 != 0) {
                int pred = compiled.index().taskIdx("T" + (i - 1));
                int succ = compiled.index().taskIdx("T" + i);
                assertTrue(plan.start()[succ] >= plan.start()[pred] + 5, "T" + i + " starts before T" + (i - 1) + " ends");
            }
        }
    }

    @Test
    void aLargeModelStillSolvesWithTheGreedyHintEnabled() {
        CpSatSolverEngine engine = CpSatTestKit.newEngine(CpSatTestKit.constraints(), CpSatTestKit.objectives(),
                new CpSatProperties());
        PlanningProblem problem = problem(150, 15, 200, false);
        SolveResult result = engine.solve(CpSatTestKit.compile(problem, List.of(), List.of()),
                CpSatTestKit.context(problem.options(), null));

        assertNotNull(result.solution());
        assertTrue(result.status() == IEnumSolverStatus.Types.OPTIMAL
                || result.status() == IEnumSolverStatus.Types.FEASIBLE, String.valueOf(result.status()));
        assertEquals(150, result.solution().assignments().size());
    }

    @Test
    void theGreedyPlanBecomesStructurallyValidAssignmentsThroughTheRegularExtractor() {
        PlanningProblem problem = problem(120, 12, 200, false);
        CompiledProblem compiled = CpSatTestKit.compile(problem, List.of(), List.of());
        BuiltModel built = CpSatTestKit.newBuilder(CpSatTestKit.constraints(), CpSatTestKit.objectives(),
                new CpSatProperties()).build(compiled, CpSatTestKit.context(problem.options(), null), BuildMode.SOLVE);
        GreedyConstructor.Plan plan = new GreedyConstructor(compiled.index(), List.of(), 5_000L).run();

        SolutionExtractor.Extracted extracted =
                SolutionExtractor.extract(built.context(), new GreedyValues(built.context(), plan));

        assertEquals(120, extracted.assignments().size());
        assertTrue(extracted.unassigned().isEmpty());
        assertTrue(new eu.isygoit.solver.check.StructuralSolutionChecker(problem, compiled.index())
                .checkRecords(extracted.assignments()).isEmpty());
    }

    @Test
    void aCompletePlanStaysCompleteAndConflictFreeAfterTheRepairStep() {
        // 30 lessons on 3 resources fit easily: the repair step must leave a complete plan complete and never break a
        // unary-resource rule (it is exercised for real by the Pilot request in the bench log, 507 of 516 before repair)
        CompiledProblem compiled = CpSatTestKit.compile(problem(30, 3, 200, false), List.of(), List.of());

        GreedyConstructor.Plan plan = new GreedyConstructor(compiled.index(), List.of(), 5_000L).run();

        assertEquals(30, plan.placed());
        for (int a = 0; a < 30; a++) {
            for (int b = a + 1; b < 30; b++) {
                int ra = compiled.index().candResource[plan.chosen()[a][0]];
                int rb = compiled.index().candResource[plan.chosen()[b][0]];
                if (ra == rb) {
                    assertTrue(plan.start()[a] + 5 <= plan.start()[b] || plan.start()[b] + 5 <= plan.start()[a]);
                }
            }
        }
    }
}
