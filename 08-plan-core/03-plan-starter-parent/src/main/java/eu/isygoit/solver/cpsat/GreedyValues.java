package eu.isygoit.solver.cpsat;

import com.google.ortools.sat.IntVar;
import com.google.ortools.sat.LinearArgument;
import com.google.ortools.sat.Literal;
import eu.isygoit.solver.index.CandidateIndex;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * The values of a {@link GreedyConstructor.Plan} seen through the model variables, so the regular
 * {@link SolutionExtractor} can turn a greedy plan into assignments exactly like a CP-SAT solution: placed tasks are
 * present, their chosen candidate literals are true, every other literal is false, and a task start is the greedy start.
 */
final class GreedyValues implements SolutionExtractor.Values {

    private final CpModelContext ctx;
    private final Set<Integer> trueVariables = new HashSet<>();
    private final Map<Integer, Long> startByVariable = new HashMap<>();

    GreedyValues(CpModelContext ctx, GreedyConstructor.Plan plan) {
        this.ctx = ctx;
        CandidateIndex index = ctx.index();
        for (int t = 0; t < index.taskCount(); t++) {
            if (plan.start()[t] < 0 || plan.chosen()[t] == null) {
                continue;
            }
            startByVariable.put(ctx.start(t).getIndex(), (long) plan.start()[t]);
            markTrue(ctx.presence(t));
            for (int candidate : plan.chosen()[t]) {
                markTrue(ctx.cand(candidate));
            }
        }
    }

    private void markTrue(Literal literal) {
        if (literal == ctx.trueLit()) {
            return;
        }
        int raw = literal.getIndex();
        trueVariables.add(raw < 0 ? -raw - 1 : raw);
    }

    @Override
    public long value(LinearArgument expression) {
        if (expression instanceof IntVar variable) {
            Long start = startByVariable.get(variable.getIndex());
            return start == null ? 0L : start;
        }
        throw new UnsupportedOperationException("greedy values only expose task start variables");
    }

    @Override
    public boolean isTrue(Literal literal) {
        if (literal == ctx.trueLit()) {
            return true;
        }
        int raw = literal.getIndex();
        boolean negated = raw < 0;
        boolean value = trueVariables.contains(negated ? -raw - 1 : raw);
        return negated ? !value : value;
    }
}
