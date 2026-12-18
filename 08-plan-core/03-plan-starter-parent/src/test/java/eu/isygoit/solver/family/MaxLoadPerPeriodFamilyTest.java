package eu.isygoit.solver.family;

import eu.isygoit.dto.request.Constraint;
import eu.isygoit.dto.request.ConstraintScope;
import eu.isygoit.dto.request.PlanningProblem;
import eu.isygoit.solver.family.FamilyKit.Sink;
import eu.isygoit.solver.family.FamilyKit.Solution;
import eu.isygoit.solver.family.FamilyKit.Validation;
import eu.isygoit.solver.family.FamilyKit.View;
import eu.isygoit.solver.spi.ModelCost;
import eu.isygoit.solver.spi.ScopeKind;
import org.junit.jupiter.api.Test;

import java.util.List;

import static eu.isygoit.solver.family.FamilyKit.map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaxLoadPerPeriodFamilyTest {

    private final MaxLoadPerPeriodFamily family = new MaxLoadPerPeriodFamily();

    private PlanningProblem problem(Constraint c) {
        return FamilyKit.problem(FamilyKit.horizon(72, 3600), "UTC", List.of(FamilyKit.resource("ana", 1)),
                List.of(FamilyKit.task("s1", 8), FamilyKit.task("s2", 8), FamilyKit.task("s3", 4)), List.of(c));
    }

    private Constraint constraint(Object metric, Integer max, Integer min) {
        java.util.Map<String, Object> params = map("period", map("unit", "DAY"));
        if (metric != null) {
            params.put("metric", metric);
        }
        if (max != null) {
            params.put("max", max);
        }
        if (min != null) {
            params.put("min", min);
        }
        return FamilyKit.hard("load", "max_load_per_period", params);
    }

    /**
     * s1 [8,16) and s2 [18,26)... both start on day 0; s3 starts on day 1.
     */
    private Sink check(Constraint c, boolean s3Selected) {
        PlanningProblem p = problem(c);
        View v = View.of(p).allCandidates();
        Solution s = new Solution(v).assign("s1", 8, 16, "ana").assign("s2", 16, 24, "ana");
        if (s3Selected) {
            s.assign("s3", 30, 34, "ana");
        }
        return FamilyKit.run(family, p, v, s, c);
    }

    @Test
    void identity() {
        assertEquals("max_load_per_period", family.type());
        assertEquals(ScopeKind.RESOURCES, family.scopeKind());
        assertEquals("plan.constraint.max_load_per_period.description", family.descriptionKey());
        assertEquals(List.of("period", "metric", "max", "min", "taskScope"), family.paramsHint());
    }

    @Test
    void validateBounds() {
        Constraint none = constraint(null, null, null);
        Validation v = new Validation(View.of(problem(none)));
        family.validate(v, none, FamilyKit.bind(family, none));
        assertTrue(v.hasError("PARAMS_INVALID"));

        Constraint inverted = constraint(null, 4, 8);
        Validation w = new Validation(View.of(problem(inverted)));
        family.validate(w, inverted, FamilyKit.bind(family, inverted));
        assertTrue(w.hasError("PARAMS_INVALID"));

        Constraint good = constraint("COUNT", 2, 0);
        Validation ok = new Validation(View.of(problem(good)));
        family.validate(ok, good, FamilyKit.bind(family, good));
        assertTrue(ok.errors.isEmpty());

        Constraint noPeriod = FamilyKit.hard("load", "max_load_per_period", map("max", 3));
        Validation x = new Validation(View.of(problem(noPeriod)));
        family.validate(x, noPeriod, FamilyKit.bind(family, noPeriod));
        assertTrue(x.hasError("MISSING_REQUIRED_FIELD"));
    }

    @Test
    void estimateIsPositiveWithCandidates() {
        Constraint c = constraint(null, 8, null);
        PlanningProblem p = problem(c);
        ModelCost cost = family.estimate(View.of(p).allCandidates(), c, FamilyKit.bind(family, c));
        assertTrue(cost.boolVars() > 0);
        assertEquals(ModelCost.ZERO, family.estimate(View.of(p), c, FamilyKit.bind(family, c)));
    }

    @Test
    void ticksExcessIsTheSoftUnit() {
        Sink sink = check(constraint(null, 8, null), true);
        assertEquals(1, sink.count());                       // day 0: 16 ticks, day 1: 4 ticks
        assertEquals(8, sink.measure());
        assertEquals("ana", sink.violations.get(0).resourceId());
        assertEquals(MaxLoadPerPeriodFamily.CODE_MAX, sink.violations.get(0).code());
    }

    @Test
    void countMetricCountsTasks() {
        Sink sink = check(constraint("COUNT", 1, null), true);
        assertEquals(1, sink.count());
        assertEquals(1, sink.measure());
        assertEquals(0, check(constraint("COUNT", 2, null), true).count());
    }

    @Test
    void minBoundReportsTheDeficitOnReachablePeriods() {
        // day 2 is reachable by s3 (window 0..68) but has no task; min 4 ticks on day 0..2
        Sink sink = check(constraint(null, null, 4), true);
        assertEquals(1, sink.count());
        assertEquals(4, sink.measure());
        assertEquals(MaxLoadPerPeriodFamily.CODE_MIN, sink.violations.get(0).code());
        // without s3 on day 1 two periods are short
        assertEquals(2, check(constraint(null, null, 4), false).count());
    }

    @Test
    void periodsOfDifferentResourcesAreIndependent() {
        Constraint c = constraint(null, 8, null);
        PlanningProblem p = FamilyKit.problem(FamilyKit.horizon(72, 3600), "UTC",
                List.of(FamilyKit.resource("ana", 1), FamilyKit.resource("ben", 1)),
                List.of(FamilyKit.task("s1", 8), FamilyKit.task("s2", 8)), List.of(c));
        View v = View.of(p).allCandidates();
        Solution s = new Solution(v).assign("s1", 8, 16, "ana").assign("s2", 16, 24, "ben");
        assertEquals(0, FamilyKit.run(family, p, v, s, c).count());
    }

    @Test
    void taskScopeRestrictsTheLoadMeasuredForEachResource() {
        Constraint c = FamilyKit.hard("night-limit", "max_load_per_period",
                map("period", map("unit", "WEEK"), "metric", "COUNT", "max", 1,
                        "taskScope", map("kind", "tag", "value", "night")));
        List<eu.isygoit.dto.request.Task> tasks = List.of(
                FamilyKit.task("night", 8, "night"), FamilyKit.task("day", 8, "day"));
        PlanningProblem p = FamilyKit.problem(FamilyKit.horizon(168, 3600), "UTC",
                List.of(FamilyKit.resource("ana", 1)), tasks, List.of(c));
        View v = View.of(p).allCandidates();
        Solution s = new Solution(v).assign("night", 8, 16, "ana").assign("day", 24, 32, "ana");

        assertEquals(0, FamilyKit.run(family, p, v, s, c).count());
    }

    // ---------------------------------------------------------------- task breaks (net load metrics)

    /** One 8-tick task fixed at [20, 28) with a 2-tick break at offset 2 (ticks 22-24): spans the day 0 / day 1 boundary. */
    private Sink checkBreakTask(String metric, int max) {
        Constraint c = constraint(metric, max, null);
        eu.isygoit.dto.request.Task base = FamilyKit.task("n1", 8);
        eu.isygoit.dto.request.Task withBreak = new eu.isygoit.dto.request.Task(base.id(), base.typeId(), base.name(),
                base.duration(), base.resourceDurations(), base.demand(), base.priority(), base.required(),
                base.prize(), base.requirements(), base.release(), base.deadline(), base.dueDate(), base.startSlots(),
                base.pin(), base.predecessors(), base.setupClass(), base.tags(), base.preferences(),
                base.attributes(), List.of(new eu.isygoit.dto.request.TaskBreak(2, 2)));
        PlanningProblem p = FamilyKit.problem(FamilyKit.horizon(72, 3600), "UTC",
                List.of(FamilyKit.resource("ana", 1)), List.of(withBreak), List.of(c));
        View v = View.of(p).allCandidates();
        v.pinned("n1", 20);
        Solution s = new Solution(v).assign("n1", 20, 28, "ana");
        return FamilyKit.run(family, p, v, s, c);
    }

    @Test
    void grossTicksCountTheWholeTaskInItsStartDay() {
        Sink sink = checkBreakTask("TICKS", 6);
        assertEquals(1, sink.count());
        assertEquals(2, sink.measure());   // day 0 holds all 8 ticks
    }

    @Test
    void netTicksRemoveTheBreakButStillCountTheTaskInItsStartDay() {
        Sink sink = checkBreakTask("NET_TICKS", 5);
        assertEquals(1, sink.count());
        assertEquals(1, sink.measure());   // day 0 holds 8 - 2 = 6 ticks
        assertEquals(0, checkBreakTask("NET_TICKS", 6).count());
    }

    @Test
    void netTicksSplitSharesTheWorkedTimeBetweenTheDaysTheTaskOverlaps() {
        // day 0: ticks 20-24 minus the break 22-24 = 2 worked; day 1: ticks 24-28 = 4 worked.
        Sink sink = checkBreakTask("NET_TICKS_SPLIT", 3);
        assertEquals(1, sink.count());
        assertEquals(1, sink.measure());   // only day 1 (4 > 3) exceeds
        assertEquals(0, checkBreakTask("NET_TICKS_SPLIT", 4).count());
    }
}
