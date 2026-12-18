package eu.isygoit.solver.objective;

import eu.isygoit.dto.request.PlanningProblem;
import eu.isygoit.dto.request.Resource;
import eu.isygoit.dto.request.params.LoadMetric;
import eu.isygoit.dto.request.params.LoadObjectiveParams;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static eu.isygoit.solver.objective.ObjectiveTestSupport.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

class MinimizeNormalizedMaxLoadObjectiveTest {

    private final MinimizeNormalizedMaxLoadObjective family = new MinimizeNormalizedMaxLoadObjective();

    @Test
    void normalizesEmployeeLoadByFte() {
        Resource fullTime = new Resource("full", null, null, 1, null, null, null, null,
                0.0, 0.0, null, null, Map.of("workforceFteMilli", 1000));
        Resource halfTime = new Resource("half", null, null, 1, null, null, null, null,
                0.0, 0.0, null, null, Map.of("workforceFteMilli", 500));
        PlanningProblem problem = problem(List.of(task("a").duration(10).build(),
                        task("b").duration(10).build(), task("c").duration(10).build()),
                List.of(fullTime, halfTime));
        FakeIndex index = new FakeIndex(problem, new int[][]{{0, 1}, {0, 1}, {0, 1}});
        FakeSolution solution = new FakeSolution(3, 2)
                .place(0, 0, 10, 0)
                .place(1, 20, 30, 1)
                .place(2, 40, 50, 1);

        assertEquals(40, family.evaluator().evaluate(ctx(problem, index, solution),
                objective("minimize_max_normalized_load", 1),
                new LoadObjectiveParams(LoadMetric.TICKS)));
    }

    @Test
    void defaultsResourcesWithoutFteMetadataToFullTime() {
        PlanningProblem problem = problem(List.of(task("a").duration(10).build()),
                List.of(resource("employee")));
        FakeIndex index = new FakeIndex(problem, new int[][]{{0}});
        FakeSolution solution = new FakeSolution(1, 1).place(0, 0, 10, 0);

        assertEquals(10, family.evaluator().evaluate(ctx(problem, index, solution),
                objective("minimize_max_normalized_load", 1),
                new LoadObjectiveParams(LoadMetric.TICKS)));
    }
}
