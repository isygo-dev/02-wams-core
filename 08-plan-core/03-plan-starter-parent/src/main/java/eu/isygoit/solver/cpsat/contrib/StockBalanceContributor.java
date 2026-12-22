package eu.isygoit.solver.cpsat.contrib;

import com.google.ortools.sat.*;
import eu.isygoit.dto.request.params.StockBalanceParams;
import eu.isygoit.solver.CompiledConstraint;
import eu.isygoit.solver.EnforcementSupport;
import eu.isygoit.solver.cpsat.CpModelContext;
import eu.isygoit.solver.cpsat.CpSatConstraintContributor;
import eu.isygoit.solver.cpsat.Enforcer;
import eu.isygoit.solver.family.StockBalanceFamily;
import eu.isygoit.solver.family.StockBalanceSupport;
import eu.isygoit.solver.index.CandidateIndex;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * CP-SAT formulation of {@code stock_balance}, using cumulative event literals so every possible event tick is checked.
 */
@Component
public class StockBalanceContributor implements CpSatConstraintContributor {

    private record EventKey(int task, StockBalanceParams.Timing timing, int tick) {
    }

    private static Literal occurredBy(CpModelContext ctx, StockBalanceSupport.MovementTask movementTask, int tick,
                                      Map<EventKey, Literal> cache) {
        StockBalanceSupport.EventRange range = movementTask.range();
        if (tick < range.minimum()) {
            return null;
        }
        if (tick >= range.maximum()) {
            return ctx.trueLit();
        }
        EventKey key = new EventKey(movementTask.task(), movementTask.movement().timing(), tick);
        return cache.computeIfAbsent(key, ignored -> {
            BoolVar occurred = ctx.model().newBoolVar("");
            LinearArgument eventTime = movementTask.movement().timing() == StockBalanceParams.Timing.START
                    ? ctx.start(movementTask.task()) : ctx.end(movementTask.task());
            ctx.model().addLessOrEqual(eventTime, tick).onlyEnforceIf(occurred);
            ctx.model().addGreaterOrEqual(eventTime, tick + 1L).onlyEnforceIf(occurred.not());
            ContribSupport.count(ctx, 1, 0, 2, 0);
            return occurred;
        });
    }

    private static Literal selectedBy(CpModelContext ctx, StockBalanceSupport.MovementTask movementTask, int tick,
                                      Map<EventKey, Literal> cache) {
        Literal occurred = occurredBy(ctx, movementTask, tick, cache);
        if (occurred == null) {
            return null;
        }
        return ctx.and(ctx.presence(movementTask.task()), occurred);
    }

    private static Literal selectedAt(CpModelContext ctx, StockBalanceSupport.MovementTask movementTask, int tick,
                                      Map<EventKey, Literal> cache) {
        Literal occurred = occurredBy(ctx, movementTask, tick, cache);
        if (occurred == null) {
            return null;
        }
        Literal before = tick == 0 ? null : occurredBy(ctx, movementTask, tick - 1, cache);
        Literal exactly = before == null ? occurred : ctx.and(occurred, before.not());
        return ctx.and(ctx.presence(movementTask.task()), exactly);
    }

    private static LinearExpr stockExpression(CpModelContext ctx, StockBalanceParams params,
                                              List<StockBalanceSupport.MovementTask> movements, int tick,
                                              long supplies, Map<EventKey, Literal> cache) {
        LinearExprBuilder stock = LinearExpr.newBuilder().add(params.initial() + supplies);
        for (StockBalanceSupport.MovementTask movementTask : movements) {
            StockBalanceParams.Movement movement = movementTask.movement();
            if (movement.kind() == StockBalanceParams.Kind.REQUIRE_LEVEL) {
                continue;
            }
            Literal selected = selectedBy(ctx, movementTask, tick, cache);
            if (selected == null) {
                continue;
            }
            long quantity = movement.quantity();
            stock.addTerm(selected, movement.kind() == StockBalanceParams.Kind.PRODUCE ? quantity : -quantity);
        }
        return stock.build();
    }

    private static void emitMinimum(CpModelContext ctx, Enforcer enforcer, LinearExpr stock, long min,
                                    long maxShortfall) {
        if (enforcer.mode() == Enforcer.Mode.SOFT) {
            IntVar shortage = ctx.model().newIntVar(0, maxShortfall, "");
            ctx.model().addGreaterOrEqual(LinearExpr.newBuilder().add(stock).add(shortage).build(), min);
            enforcer.penalizeMeasure(shortage.build(), maxShortfall, -1);
            ContribSupport.count(ctx, 0, 1, 1, 0);
            return;
        }
        ContribSupport.enforce(ctx.model().addGreaterOrEqual(stock, min), enforcer.instance());
        ContribSupport.count(ctx, 0, 0, 1, 0);
    }

    private static void emitMaximum(CpModelContext ctx, Enforcer enforcer, LinearExpr stock, long max,
                                    long maxExcess) {
        if (enforcer.mode() == Enforcer.Mode.SOFT) {
            IntVar excess = ctx.model().newIntVar(0, maxExcess, "");
            ctx.model().addLessOrEqual(LinearExpr.newBuilder().add(stock).addTerm(excess, -1).build(), max);
            enforcer.penalizeMeasure(excess.build(), maxExcess, -1);
            ContribSupport.count(ctx, 0, 1, 1, 0);
            return;
        }
        ContribSupport.enforce(ctx.model().addLessOrEqual(stock, max), enforcer.instance());
        ContribSupport.count(ctx, 0, 0, 1, 0);
    }

    private static void emitRequirement(CpModelContext ctx, Enforcer enforcer, LinearExpr stock, Literal selected,
                                        long required, long maxDeficit, int task) {
        if (selected == null) {
            return;
        }
        if (enforcer.mode() == Enforcer.Mode.SOFT) {
            IntVar deficit = ctx.model().newIntVar(0, maxDeficit, "");
            com.google.ortools.sat.Constraint level = ctx.model().addGreaterOrEqual(
                    LinearExpr.newBuilder().add(stock).add(deficit).build(), required);
            ContribSupport.enforce(level, selected == ctx.trueLit() ? null : selected);
            if (selected != ctx.trueLit()) {
                ctx.model().addLessOrEqual(LinearExpr.newBuilder().add(deficit)
                        .addTerm(selected, -required).build(), 0);
            }
            enforcer.penalizeMeasure(deficit.build(), maxDeficit, task);
            ContribSupport.count(ctx, 0, 1, selected == ctx.trueLit() ? 1 : 2, 0);
            return;
        }
        ContribSupport.enforce(ctx.model().addGreaterOrEqual(stock, required), enforcer.instance(), selected);
        ContribSupport.count(ctx, 0, 0, 1, 0);
    }

    @Override
    public String type() {
        return StockBalanceFamily.TYPE;
    }

    @Override
    public EnforcementSupport support() {
        return EnforcementSupport.ALL;
    }

    @Override
    public void apply(CpModelContext ctx, CompiledConstraint constraint, Enforcer enforcer) {
        StockBalanceParams params = (StockBalanceParams) constraint.params();
        CandidateIndex index = ctx.index();
        List<StockBalanceSupport.MovementTask> movements = StockBalanceSupport.movementTasks(index, params);
        int[] ticks = StockBalanceSupport.eventTicks(index, params, movements);
        Map<EventKey, Literal> cache = new HashMap<>();
        Map<Integer, Long> suppliesAt = new HashMap<>();
        if (params.supplies() != null) {
            for (StockBalanceParams.Supply supply : params.supplies()) {
                int tick = index.horizon().floorTick(supply.at());
                suppliesAt.merge(tick, supply.quantity(), Long::sum);
            }
        }
        long totalSupplies = 0;
        long totalProduction = 0;
        long totalConsumption = 0;
        for (StockBalanceParams.Supply supply : params.supplies() == null ? List.<StockBalanceParams.Supply>of()
                : params.supplies()) {
            totalSupplies += supply.quantity();
        }
        for (StockBalanceSupport.MovementTask movementTask : movements) {
            StockBalanceParams.Movement movement = movementTask.movement();
            if (movement.kind() == StockBalanceParams.Kind.PRODUCE) {
                totalProduction += movement.quantity();
            } else if (movement.kind() == StockBalanceParams.Kind.CONSUME) {
                totalConsumption += movement.quantity();
            }
        }
        long maxShortfall = params.min() == null ? 0 : params.min() + totalConsumption;
        long maxExcess = params.max() == null ? 0
                : Math.max(0, params.initial() + totalSupplies + totalProduction - params.max());
        long cumulativeSupplies = 0;
        int tickCount = 0;
        for (int tick : ticks) {
            if (++tickCount % 1024 == 0) {
                ctx.checkpoint();
            }
            cumulativeSupplies += suppliesAt.getOrDefault(tick, 0L);
            LinearExpr stock = stockExpression(ctx, params, movements, tick, cumulativeSupplies, cache);
            if (params.min() != null) {
                emitMinimum(ctx, enforcer, stock, params.min(), maxShortfall);
            }
            if (params.max() != null) {
                emitMaximum(ctx, enforcer, stock, params.max(), maxExcess);
            }
            for (StockBalanceSupport.MovementTask movementTask : movements) {
                StockBalanceParams.Movement movement = movementTask.movement();
                if (movement.kind() == StockBalanceParams.Kind.REQUIRE_LEVEL
                        && tick >= movementTask.range().minimum() && tick <= movementTask.range().maximum()) {
                    emitRequirement(ctx, enforcer, stock,
                            selectedAt(ctx, movementTask, tick, cache), movement.quantity(),
                            movement.quantity() + totalConsumption, movementTask.task());
                }
            }
        }
    }
}
