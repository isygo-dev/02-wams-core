package eu.isygoit.solver.objective;

import eu.isygoit.dto.request.Objective;
import eu.isygoit.dto.request.Resource;
import eu.isygoit.dto.request.params.LoadMetric;
import eu.isygoit.dto.request.params.LoadObjectiveParams;
import eu.isygoit.solver.spi.*;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class MinimizeNormalizedMaxLoadObjective extends AbstractObjectiveFamily {

    public static final String TYPE = "minimize_max_normalized_load";
    public static final String FTE_ATTRIBUTE = "workforceFteMilli";
    public static final int DEFAULT_FTE_MILLI = 1000;

    public MinimizeNormalizedMaxLoadObjective() {
        super(TYPE, LoadObjectiveParams.class, false, List.of("metric"), ScopeKind.RESOURCES);
    }

    @Override
    protected void validateParams(ValidationContext ctx, Objective objective, Object params) {
        for (Resource resource : ctx.problem().resources()) {
            try {
                ObjectiveMath.fteMilli(resource);
            } catch (IllegalArgumentException exception) {
                ctx.error(OBJECTIVE_PARAMS_INVALID, path(ctx, objective, "resources"),
                        "resource '" + resource.id() + "' has an invalid " + FTE_ATTRIBUTE + " attribute");
            }
        }
    }

    @Override
    public ModelCost estimate(CandidateIndexView index, Objective objective, Object params) {
        return new ModelCost(0, 1, index.resourceCount(), 0, 0, 0);
    }

    @Override
    protected long evaluate(CheckContext ctx, Objective objective, Object params) {
        LoadMetric metric = ObjectiveMath.metricOf(params);
        boolean[] has = ObjectiveMath.resourcesWithCandidates(ctx.index());
        long max = 0;
        for (int resourceIndex : ctx.index().resolveResources(objective.scope())) {
            if (!has[resourceIndex]) {
                continue;
            }
            long load = ObjectiveMath.load(ctx.index(), ctx.solution(), resourceIndex, metric);
            int fteMilli = ObjectiveMath.fteMilli(ctx.problem().resources().get(resourceIndex));
            long normalizedLoad = (Math.multiplyExact(load, DEFAULT_FTE_MILLI) + fteMilli - 1L) / fteMilli;
            max = Math.max(max, normalizedLoad);
        }
        return max;
    }
}
