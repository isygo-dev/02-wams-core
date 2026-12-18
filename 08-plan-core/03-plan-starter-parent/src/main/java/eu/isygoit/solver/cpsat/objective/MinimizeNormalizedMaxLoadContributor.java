package eu.isygoit.solver.cpsat.objective;

import com.google.ortools.sat.IntVar;
import com.google.ortools.sat.LinearExpr;
import com.google.ortools.sat.LinearExprBuilder;
import eu.isygoit.dto.request.params.LoadMetric;
import eu.isygoit.solver.CompiledObjective;
import eu.isygoit.solver.cpsat.CpModelContext;
import eu.isygoit.solver.cpsat.CpSatObjectiveContributor;
import eu.isygoit.solver.cpsat.ObjectiveSink;
import eu.isygoit.solver.index.CandidateIndex;
import eu.isygoit.solver.objective.MinimizeNormalizedMaxLoadObjective;
import eu.isygoit.solver.objective.ObjectiveMath;
import eu.isygoit.util.ScaledMath;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public final class MinimizeNormalizedMaxLoadContributor implements CpSatObjectiveContributor {

    @Override
    public String type() {
        return MinimizeNormalizedMaxLoadObjective.TYPE;
    }

    @Override
    public void contribute(CpModelContext ctx, CompiledObjective objective, ObjectiveSink sink) {
        long weight = objective.objective().weight();
        if (weight == 0) {
            return;
        }
        CandidateIndex index = ctx.index();
        LoadMetric metric = ObjectiveMath.metricOf(objective.params());
        boolean[] has = ObjectiveMath.resourcesWithCandidates(index);
        long[] upperBounds = ObjectiveMath.loadUpperBounds(index, metric);
        List<Integer> resources = new ArrayList<>();
        long upperBound = 0;
        for (int resourceIndex : index.resolveResources(objective.objective().scope())) {
            if (!has[resourceIndex]) {
                continue;
            }
            int fteMilli = ObjectiveMath.fteMilli(ctx.problem().resources().get(resourceIndex));
            long normalizedUpperBound = ceilDivide(
                    ScaledMath.mulExact(upperBounds[resourceIndex],
                            MinimizeNormalizedMaxLoadObjective.DEFAULT_FTE_MILLI), fteMilli);
            upperBound = Math.max(upperBound, normalizedUpperBound);
            resources.add(resourceIndex);
        }
        if (upperBound == 0) {
            return;
        }
        long coefficient = ObjectiveTerms.coef(weight, 1, MinimizeNormalizedMaxLoadObjective.TYPE);
        IntVar maximum = ctx.newTierVar("normalized_maxload_" + objective.index(), 0, upperBound);
        for (int i = 0; i < resources.size(); i++) {
            if (ObjectiveTerms.checkpointDue(i)) {
                ctx.checkpoint();
            }
            int resourceIndex = resources.get(i);
            int fteMilli = ObjectiveMath.fteMilli(ctx.problem().resources().get(resourceIndex));
            LinearExprBuilder normalizedLoadBound = LinearExpr.newBuilder()
                    .addTerm(ctx.load(resourceIndex, metric),
                            MinimizeNormalizedMaxLoadObjective.DEFAULT_FTE_MILLI)
                    .addTerm(maximum, -fteMilli);
            ctx.model().addLessOrEqual(normalizedLoadBound.build(), 0);
        }
        ctx.count(0, 0, resources.size(), 0);
        ObjectiveTerms.Accumulator accumulator = new ObjectiveTerms.Accumulator();
        accumulator.add(maximum, coefficient, 0, ScaledMath.mulExact(coefficient, upperBound));
        accumulator.flush(sink, objective.tier(), MinimizeNormalizedMaxLoadObjective.TYPE);
    }

    private long ceilDivide(long value, long divisor) {
        return value == 0 ? 0 : Math.addExact(value, divisor - 1L) / divisor;
    }
}
