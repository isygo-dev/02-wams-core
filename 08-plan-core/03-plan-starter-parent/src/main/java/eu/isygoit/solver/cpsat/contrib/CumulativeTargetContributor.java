package eu.isygoit.solver.cpsat.contrib;

import com.google.ortools.sat.BoolVar;
import com.google.ortools.sat.CpModel;
import com.google.ortools.sat.IntVar;
import com.google.ortools.sat.LinearExpr;
import com.google.ortools.sat.LinearExprBuilder;
import com.google.ortools.sat.Literal;
import eu.isygoit.dto.request.params.CumulativeTargetParams;
import eu.isygoit.solver.CompiledConstraint;
import eu.isygoit.solver.EnforcementSupport;
import eu.isygoit.solver.cpsat.CpModelContext;
import eu.isygoit.solver.cpsat.CpSatConstraintContributor;
import eu.isygoit.solver.cpsat.Enforcer;
import eu.isygoit.solver.family.CumulativeTargetFamily;
import eu.isygoit.solver.family.NoOverlapFamily;
import eu.isygoit.solver.index.CandidateIndex;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * CP-SAT formulation of {@code cumulative_target}: the counted literal of a task is "selected and inside the window"
 * (a constant when the task's domain lies entirely inside the window, the task is skipped when it can never be inside,
 * otherwise reified from its start and end variables). The sum {@code quantityPerTask * counted} is bounded below by
 * {@code target} and above by {@code cap}. HARD / RELAXABLE / explain enforce the linear bound with the instance literal;
 * SOFT penalises the integer deficit / excess through {@link Enforcer#penalizeMeasure} (unit = quantity units, the
 * checker's measure). Stateless; used only on the building thread.
 */
@Component
public class CumulativeTargetContributor implements CpSatConstraintContributor {

    private static final int CHECKPOINT_EVERY = 1024;

    @Override
    public String type() {
        return CumulativeTargetFamily.TYPE;
    }

    @Override
    public EnforcementSupport support() {
        return EnforcementSupport.ALL;
    }

    @Override
    public void apply(CpModelContext ctx, CompiledConstraint constraint, Enforcer enforcer) {
        CumulativeTargetParams p = (CumulativeTargetParams) constraint.params();
        CandidateIndex index = ctx.index();
        int[] bounds = CumulativeTargetFamily.bounds(index.horizon(), p);
        int windowStart = bounds[0];
        int deadline = bounds[1];
        long quantity = p.quantityPerTask();

        List<Literal> counted = new ArrayList<>();
        int iterations = 0;
        for (int t : index.resolveTasks(constraint.constraint().scope())) {
            if (++iterations % CHECKPOINT_EVERY == 0) {
                ctx.checkpoint();
            }
            long minEnd = (long) index.estStart(t) + minDuration(index, t);
            long maxEnd = (long) index.lstStart(t) + NoOverlapFamily.maxDuration(index, t);
            boolean startNever = windowStart != CumulativeTargetFamily.NONE && index.lstStart(t) < windowStart;
            boolean endNever = deadline != CumulativeTargetFamily.NONE && minEnd > deadline;
            if (startNever || endNever) {
                continue;
            }
            boolean startSure = windowStart == CumulativeTargetFamily.NONE || index.estStart(t) >= windowStart;
            boolean endSure = deadline == CumulativeTargetFamily.NONE || maxEnd <= deadline;
            Literal inside = ctx.trueLit();
            if (!startSure) {
                inside = ctx.and(inside, startsAtOrAfter(ctx, t, windowStart));
            }
            if (!endSure) {
                inside = ctx.and(inside, endsAtOrBefore(ctx, t, deadline));
            }
            counted.add(ctx.and(ctx.presence(t), inside));
        }

        long total = quantity * counted.size();
        if (p.target() != null && p.target() > 0) {
            emitTarget(ctx, enforcer, counted, quantity, p.target());
        }
        if (p.cap() != null && total > p.cap()) {
            emitCap(ctx, enforcer, counted, quantity, p.cap(), total);
        }
    }

    private static int minDuration(CandidateIndex index, int task) {
        int min = Integer.MAX_VALUE;
        for (int c = index.candidateBegin(task); c < index.candidateEnd(task); c++) {
            min = Math.min(min, index.candidateDuration(c));
        }
        return min == Integer.MAX_VALUE ? index.duration(task) : min;
    }

    /**
     * @return a literal equivalent to {@code start(t) >= tick}
     */
    private static Literal startsAtOrAfter(CpModelContext ctx, int task, int tick) {
        CpModel model = ctx.model();
        BoolVar literal = model.newBoolVar("");
        model.addGreaterOrEqual(ctx.start(task), tick).onlyEnforceIf(literal);
        model.addLessOrEqual(ctx.start(task), tick - 1L).onlyEnforceIf(literal.not());
        ContribSupport.count(ctx, 1, 0, 2, 0);
        return literal;
    }

    /**
     * @return a literal equivalent to {@code end(t) <= tick}
     */
    private static Literal endsAtOrBefore(CpModelContext ctx, int task, int tick) {
        CpModel model = ctx.model();
        BoolVar literal = model.newBoolVar("");
        model.addLessOrEqual(ctx.end(task), tick).onlyEnforceIf(literal);
        model.addGreaterOrEqual(ctx.end(task), tick + 1L).onlyEnforceIf(literal.not());
        ContribSupport.count(ctx, 1, 0, 2, 0);
        return literal;
    }

    private static void emitTarget(CpModelContext ctx, Enforcer enforcer, List<Literal> counted, long quantity,
                                   long target) {
        if (enforcer.mode() == Enforcer.Mode.SOFT) {
            IntVar deficit = ctx.model().newIntVar(0, target, "");
            if (enforcer.penalizeMeasure(deficit.build(), target, -1)) {
                LinearExprBuilder builder = LinearExpr.newBuilder().add(deficit);
                for (Literal literal : counted) {
                    builder.addTerm(literal, quantity);
                }
                ctx.model().addGreaterOrEqual(builder.build(), target);
                ContribSupport.count(ctx, 0, 1, 1, 0);
                return;
            }
        }
        Literal instance = enforcer.instance();
        ContribSupport.enforce(ctx.model().addGreaterOrEqual(sum(counted, quantity), target), instance);
        ContribSupport.count(ctx, 0, 0, 1, 0);
    }

    private static void emitCap(CpModelContext ctx, Enforcer enforcer, List<Literal> counted, long quantity,
                                long cap, long total) {
        if (enforcer.mode() == Enforcer.Mode.SOFT) {
            long maxExcess = total - cap;
            IntVar excess = ctx.model().newIntVar(0, maxExcess, "");
            if (enforcer.penalizeMeasure(excess.build(), maxExcess, -1)) {
                LinearExprBuilder builder = LinearExpr.newBuilder().add(excess);
                for (Literal literal : counted) {
                    builder.addTerm(literal, -quantity);
                }
                ctx.model().addGreaterOrEqual(builder.build(), -cap);
                ContribSupport.count(ctx, 0, 1, 1, 0);
                return;
            }
        }
        Literal instance = enforcer.instance();
        ContribSupport.enforce(ctx.model().addLessOrEqual(sum(counted, quantity), cap), instance);
        ContribSupport.count(ctx, 0, 0, 1, 0);
    }

    private static LinearExpr sum(List<Literal> counted, long quantity) {
        LinearExprBuilder builder = LinearExpr.newBuilder();
        for (Literal literal : counted) {
            builder.addTerm(literal, quantity);
        }
        return builder.build();
    }
}
