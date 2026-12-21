package eu.isygoit.solver.family;

import eu.isygoit.dto.request.Constraint;
import eu.isygoit.dto.request.params.MinWeeklyRestParams;
import eu.isygoit.dto.request.params.PeriodSpec;
import eu.isygoit.enums.IEnumEnforcement;
import eu.isygoit.solver.spi.*;
import org.springframework.stereotype.Component;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Requires each scoped resource to have at least one continuous rest window per complete Monday-to-Monday week.
 * The constraint is designed for fixed-time roster tasks, where the candidate start is known before solving.
 */
@Component
public class MinWeeklyRestFamily implements ConstraintFamily {

    public static final String TYPE = "min_weekly_rest";
    public static final String CODE = "MIN_WEEKLY_REST_NOT_REACHED";
    private static final PeriodSpec WEEK = new PeriodSpec(PeriodSpec.Unit.WEEK, null);

    static int longestRest(int weekStart, int weekEnd, List<int[]> assignments) {
        List<int[]> ordered = assignments.stream()
                .map(interval -> new int[]{Math.max(weekStart, interval[0]), Math.min(weekEnd, interval[1])})
                .filter(interval -> interval[0] < interval[1])
                .sorted(Comparator.comparingInt(interval -> interval[0]))
                .toList();
        int cursor = weekStart;
        int longest = 0;
        for (int[] interval : ordered) {
            longest = Math.max(longest, interval[0] - cursor);
            cursor = Math.max(cursor, interval[1]);
        }
        return Math.max(longest, weekEnd - cursor);
    }

    public static boolean isCompleteWeek(CandidateIndexView index, int lo, int hi, ZoneId zone) {
        Instant start = index.horizon().toInstant(lo);
        Instant end = index.horizon().toInstant(hi);
        LocalDateTime localStart = LocalDateTime.ofInstant(start, zone);
        LocalDateTime localEnd = LocalDateTime.ofInstant(end, zone);
        return localStart.getDayOfWeek() == DayOfWeek.MONDAY && localStart.toLocalTime().toSecondOfDay() == 0
                && localEnd.getDayOfWeek() == DayOfWeek.MONDAY && localEnd.toLocalTime().toSecondOfDay() == 0;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public Class<?> paramsType() {
        return MinWeeklyRestParams.class;
    }

    @Override
    public Set<IEnumEnforcement.Types> supportedEnforcements() {
        return FamilySupport.HARD_ONLY;
    }

    @Override
    public String descriptionKey() {
        return "plan.constraint.min_weekly_rest.description";
    }

    @Override
    public List<String> paramsHint() {
        return List.of("minRestTicks");
    }

    @Override
    public ScopeKind scopeKind() {
        return ScopeKind.RESOURCES;
    }

    @Override
    public void validate(ValidationContext ctx, Constraint constraint, Object params) {
        if (!(params instanceof MinWeeklyRestParams p)) {
            return;
        }
        int weekTicks = 7 * 24 * 60 * 60 / ctx.problem().horizon().tickSeconds();
        if (p.minRestTicks() < 1 || p.minRestTicks() > weekTicks) {
            ctx.error("PARAMS_INVALID", FamilySupport.path(ctx, constraint, "params.minRestTicks"),
                    "params.minRestTicks must be positive and shorter than one week");
        }
        try {
            int[][] byResource = FamilySupport.candidatesByResource(ctx.index());
            for (int r : ctx.index().resolveResources(constraint.scope())) {
                for (int c : byResource[r]) {
                    int task = ctx.index().candidateTask(c);
                    if (ctx.index().estStart(task) != ctx.index().lstStart(task)) {
                        ctx.error("MIN_WEEKLY_REST_REQUIRES_FIXED_TASKS",
                                FamilySupport.path(ctx, constraint, "scope"),
                                "task '" + ctx.index().taskId(task) + "' has a variable start");
                        return;
                    }
                }
            }
        } catch (UnsupportedOperationException lightView) {
            // Validation may run on the LIGHT index (no candidates yet): the fixed-start requirement is then
            // enforced when the CP-SAT model is built (MinWeeklyRestContributor) against the real index.
        }
    }

    @Override
    public ModelCost estimate(CandidateIndexView index, Constraint constraint, Object params) {
        if (!(params instanceof MinWeeklyRestParams p) || p.minRestTicks() <= 0) {
            return ModelCost.ZERO;
        }
        long ticksPerWeek = 7L * 24 * 60 * 60 / index.horizon().tickSeconds();
        long weeks = (index.horizonTicks() + ticksPerWeek - 1) / ticksPerWeek;
        long candidates = 0;
        int[][] byResource = FamilySupport.candidatesByResource(index);
        for (int r : index.resolveResources(constraint.scope())) {
            candidates += byResource[r].length;
        }
        if (candidates == 0 || weeks == 0) {
            return ModelCost.ZERO;
        }
        long windows = candidates * (long) weeks + index.resolveResources(constraint.scope()).length * (long) weeks;
        return new ModelCost(windows, 0, windows * 2, 0, 0, 0);
    }

    @Override
    public ConstraintChecker checker() {
        return (ctx, constraint, params, sink) -> {
            MinWeeklyRestParams p = (MinWeeklyRestParams) params;
            CandidateIndexView index = ctx.index();
            int[][] weeks = PeriodBuckets.tile(index.horizon(), FamilySupport.zone(ctx.problem()), WEEK);
            int[] lo = weeks[0];
            int[] hi = weeks[1];
            ZoneId zone = FamilySupport.zone(ctx.problem());
            for (int r : index.resolveResources(constraint.scope())) {
                int[] tasks = ctx.solution().tasksOfResource(r);
                for (int week = 0; week < lo.length; week++) {
                    if (!isCompleteWeek(index, lo[week], hi[week], zone)) {
                        continue;
                    }
                    List<int[]> assignments = new ArrayList<>();
                    for (int task : tasks) {
                        if (ctx.solution().start(task) < hi[week] && ctx.solution().end(task) > lo[week]) {
                            assignments.add(new int[]{ctx.solution().start(task), ctx.solution().end(task)});
                        }
                    }
                    if (assignments.isEmpty()) {
                        continue;
                    }
                    int longest = longestRest(lo[week], hi[week], assignments);
                    if (longest < p.minRestTicks()) {
                        sink.violation(null, index.resourceId(r), CODE,
                                "resource " + index.resourceId(r) + " has only " + longest
                                        + " ticks of continuous rest in the week starting at "
                                        + index.horizon().toInstant(lo[week]), p.minRestTicks() - longest);
                    }
                }
            }
        };
    }

}
