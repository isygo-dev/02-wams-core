package eu.isygoit.solver.family;

import eu.isygoit.dto.request.Constraint;
import eu.isygoit.dto.request.Horizon;
import eu.isygoit.dto.request.params.CumulativeTargetParams;
import eu.isygoit.enums.IEnumEnforcement;
import eu.isygoit.solver.spi.*;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Constraint family {@code cumulative_target}: the selected tasks of the scope that lie inside the window
 * {@code [windowStart, deadline]} contribute {@code quantityPerTask} units each; the total must reach {@code target}
 * and must not exceed {@code cap}. Both bounds are optional (at least one is required).
 * <p>
 * Semantics (model and checker): a task is counted when it is selected, starts at or after {@code windowStart} and ends
 * at or before {@code deadline} (absent bound = open). HARD, SOFT and RELAXABLE: the measure is the number of units
 * missing for the target ({@link #CODE_TARGET}) or in excess of the cap ({@link #CODE_CAP}). To give the target and
 * the cap different strength, declare two constraints. Stateless, thread-safe; units are the task quantities, times are
 * ticks.
 */
@Component
public class CumulativeTargetFamily implements ConstraintFamily {

    /**
     * Family id.
     */
    public static final String TYPE = "cumulative_target";
    /**
     * Violation code: the total is below the target.
     */
    public static final String CODE_TARGET = "CUMULATIVE_TARGET_NOT_MET";
    /**
     * Violation code: the total is above the cap.
     */
    public static final String CODE_CAP = "CUMULATIVE_CAP_EXCEEDED";
    /**
     * Marker of an absent bound tick.
     */
    public static final int NONE = Integer.MIN_VALUE;

    /**
     * Converts the window bounds to ticks (clamped to {@code [0, horizonTicks]}); the instants were validated as aligned.
     *
     * @return {@code {windowStart, deadline}}, {@link #NONE} for an absent bound
     */
    public static int[] bounds(Horizon horizon, CumulativeTargetParams p) {
        return new int[]{toTick(horizon, p.windowStart()), toTick(horizon, p.deadline())};
    }

    private static int toTick(Horizon horizon, Instant instant) {
        if (instant == null) {
            return NONE;
        }
        return Math.max(0, Math.min((int) horizon.horizonTicks(), horizon.floorTick(instant)));
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public Class<?> paramsType() {
        return CumulativeTargetParams.class;
    }

    @Override
    public Set<IEnumEnforcement.Types> supportedEnforcements() {
        return FamilySupport.ALL_ENFORCEMENTS;
    }

    @Override
    public String descriptionKey() {
        return "plan.constraint.cumulative_target.description";
    }

    @Override
    public List<String> paramsHint() {
        return List.of("quantityPerTask", "target", "cap", "windowStart", "deadline");
    }

    @Override
    public ScopeKind scopeKind() {
        return ScopeKind.TASKS;
    }

    @Override
    public void validate(ValidationContext ctx, Constraint constraint, Object params) {
        if (!(params instanceof CumulativeTargetParams p)) {
            return;
        }
        if (p.quantityPerTask() == null || p.quantityPerTask() < 1) {
            ctx.error("PARAMS_INVALID", FamilySupport.path(ctx, constraint, "params.quantityPerTask"),
                    "params.quantityPerTask must be >= 1");
        }
        if (p.target() == null && p.cap() == null) {
            ctx.error("PARAMS_INVALID", FamilySupport.path(ctx, constraint, "params.target"),
                    "at least one of params.target and params.cap is required");
        }
        if (p.target() != null && p.target() < 0) {
            ctx.error("PARAMS_INVALID", FamilySupport.path(ctx, constraint, "params.target"),
                    "params.target must be >= 0");
        }
        if (p.cap() != null && p.cap() < 0) {
            ctx.error("PARAMS_INVALID", FamilySupport.path(ctx, constraint, "params.cap"),
                    "params.cap must be >= 0");
        }
        if (p.target() != null && p.cap() != null && p.cap() < p.target()) {
            ctx.error("PARAMS_INVALID", FamilySupport.path(ctx, constraint, "params.cap"),
                    "params.cap must be >= params.target");
        }
        if (p.windowStart() != null) {
            ctx.tick(p.windowStart(), FamilySupport.path(ctx, constraint, "params.windowStart"));
        }
        if (p.deadline() != null) {
            ctx.tick(p.deadline(), FamilySupport.path(ctx, constraint, "params.deadline"));
        }
        if (p.windowStart() != null && p.deadline() != null && p.windowStart().isAfter(p.deadline())) {
            ctx.error("PARAMS_INVALID", FamilySupport.path(ctx, constraint, "params.deadline"),
                    "params.deadline must not be before params.windowStart");
        }
    }

    @Override
    public ModelCost estimate(CandidateIndexView index, Constraint constraint, Object params) {
        if (!(params instanceof CumulativeTargetParams p)) {
            return ModelCost.ZERO;
        }
        long tasks = index.resolveTasks(constraint.scope()).length;
        long bounds = (p.target() != null ? 1 : 0) + (p.cap() != null ? 1 : 0);
        // worst case: two reification literals, one product literal and four implications per task, plus the sums
        return new ModelCost(3 * tasks, bounds, 6 * tasks + bounds, 0, 0, 0);
    }

    @Override
    public ConstraintChecker checker() {
        return new Checker();
    }

    /**
     * Independent checker: sums the quantity of the selected tasks inside the window.
     */
    static final class Checker implements ConstraintChecker {
        @Override
        public void check(CheckContext ctx, Constraint constraint, Object params, ViolationSink sink) {
            if (!(params instanceof CumulativeTargetParams p) || p.quantityPerTask() == null) {
                return;
            }
            CandidateIndexView index = ctx.index();
            SolutionView solution = ctx.solution();
            int[] bounds = bounds(index.horizon(), p);
            long total = 0;
            for (int t : index.resolveTasks(constraint.scope())) {
                if (!solution.selected(t)) {
                    continue;
                }
                if (bounds[0] != NONE && solution.start(t) < bounds[0]) {
                    continue;
                }
                if (bounds[1] != NONE && solution.end(t) > bounds[1]) {
                    continue;
                }
                total += p.quantityPerTask();
            }
            if (p.target() != null && total < p.target()) {
                sink.violation(null, null, CODE_TARGET,
                        "cumulative quantity " + total + " is below the target " + p.target(), p.target() - total);
            }
            if (p.cap() != null && total > p.cap()) {
                sink.violation(null, null, CODE_CAP,
                        "cumulative quantity " + total + " exceeds the cap " + p.cap(), total - p.cap());
            }
        }
    }
}
