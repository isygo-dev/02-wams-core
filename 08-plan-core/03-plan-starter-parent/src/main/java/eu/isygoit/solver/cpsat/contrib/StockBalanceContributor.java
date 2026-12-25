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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * CP-SAT formulation of {@code stock_balance}, using cumulative event literals so every possible event tick is checked.
 */
@Component
public class StockBalanceContributor implements CpSatConstraintContributor {

    private static Literal occurredBy(CpModelContext ctx, StockBalanceSupport.MovementTask movementTask, int tick) {
        StockBalanceSupport.EventRange range = movementTask.range();
        if (tick < range.minimum()) {
            return null;
        }
        if (tick >= range.maximum()) {
            return ctx.trueLit();
        }
        return movementTask.movement().timing() == StockBalanceParams.Timing.START
                ? ctx.startsBy(movementTask.task(), tick) : ctx.endsBy(movementTask.task(), tick);
    }

    private static Literal selectedBy(CpModelContext ctx, StockBalanceSupport.MovementTask movementTask, int tick) {
        Literal occurred = occurredBy(ctx, movementTask, tick);
        if (occurred == null) {
            return null;
        }
        return ctx.and(ctx.presence(movementTask.task()), occurred);
    }

    private static Literal selectedAt(CpModelContext ctx, StockBalanceSupport.MovementTask movementTask, int tick) {
        Literal occurred = occurredBy(ctx, movementTask, tick);
        if (occurred == null) {
            return null;
        }
        Literal before = tick == 0 ? null : occurredBy(ctx, movementTask, tick - 1);
        Literal exactly = before == null ? occurred : ctx.and(occurred, before.not());
        return ctx.and(ctx.presence(movementTask.task()), exactly);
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
        // A stock can never be negative: a missing min is a floor of 0.
        long min = params.min() == null ? 0 : params.min();
        long maxShortfall = min + totalConsumption;
        long maxExcess = params.max() == null ? 0
                : Math.max(0, params.initial() + totalSupplies + totalProduction - params.max());
        // The level is carried from one tick to the next, so a movement only appears in the ticks where it can still
        // happen: model size is O(ticks + sum of event ranges) instead of O(ticks x movements).
        List<StockBalanceSupport.MovementTask> pending = movements.stream()
                .filter(task -> task.movement().kind() != StockBalanceParams.Kind.REQUIRE_LEVEL)
                .sorted(Comparator.comparingInt(task -> task.range().minimum()))
                .toList();
        List<StockBalanceSupport.MovementTask> requirements = movements.stream()
                .filter(task -> task.movement().kind() == StockBalanceParams.Kind.REQUIRE_LEVEL)
                .toList();
        List<Active> active = new ArrayList<>();
        int next = 0;
        IntVar previous = null;
        int tickCount = 0;
        for (int tick : ticks) {
            if (++tickCount % 1024 == 0) {
                ctx.checkpoint();
            }
            long supplied = suppliesAt.getOrDefault(tick, 0L);
            while (next < pending.size() && pending.get(next).range().minimum() <= tick) {
                active.add(new Active(pending.get(next++)));
            }
            LinearExprBuilder change = LinearExpr.newBuilder();
            if (previous == null) {
                change.add(params.initial() + supplied);
            } else {
                change.add(supplied).addTerm(previous, 1);
            }
            for (Iterator<Active> iterator = active.iterator(); iterator.hasNext(); ) {
                Active item = iterator.next();
                StockBalanceParams.Movement movement = item.task.movement();
                long quantity = movement.kind() == StockBalanceParams.Kind.PRODUCE
                        ? movement.quantity() : -movement.quantity();
                Literal selected = selectedBy(ctx, item.task, tick);
                if (selected != null && selected != item.selected) {
                    change.addTerm(selected, quantity);
                    if (item.selected != null) {
                        change.addTerm(item.selected, -quantity);
                    }
                    item.selected = selected;
                }
                if (tick >= item.task.range().maximum()) {
                    iterator.remove();
                }
            }
            IntVar level = ctx.model().newIntVar(params.initial() - totalConsumption,
                    params.initial() + totalSupplies + totalProduction, "");
            ctx.model().addEquality(level, change.build());
            ContribSupport.count(ctx, 0, 1, 1, 0);
            previous = level;
            LinearExpr stock = LinearExpr.term(level, 1);
            if (maxShortfall > 0) {
                emitMinimum(ctx, enforcer, stock, min, maxShortfall);
            }
            if (params.max() != null) {
                emitMaximum(ctx, enforcer, stock, params.max(), maxExcess);
            }
            for (StockBalanceSupport.MovementTask movementTask : requirements) {
                StockBalanceParams.Movement movement = movementTask.movement();
                if (tick >= movementTask.range().minimum() && tick <= movementTask.range().maximum()) {
                    emitRequirement(ctx, enforcer, stock,
                            selectedAt(ctx, movementTask, tick), movement.quantity(),
                            movement.quantity() + totalConsumption, movementTask.task());
                }
            }
        }
    }

    private static final class Active {
        private final StockBalanceSupport.MovementTask task;
        private Literal selected;

        private Active(StockBalanceSupport.MovementTask task) {
            this.task = task;
        }
    }
}
