package eu.isygoit.solver.family;

import eu.isygoit.dto.request.Constraint;
import eu.isygoit.dto.request.ConstraintScope;
import eu.isygoit.dto.request.params.StockBalanceParams;
import eu.isygoit.enums.IEnumEnforcement;
import eu.isygoit.solver.spi.*;
import org.springframework.stereotype.Component;

import java.math.BigInteger;
import java.util.List;
import java.util.Set;

/**
 * Constraint family {@code stock_balance}: tracks stock changes at fixed supply ticks and selected task event ticks.
 */
@Component
public class StockBalanceFamily implements ConstraintFamily {

    public static final String TYPE = "stock_balance";
    public static final String CODE_BELOW_MIN = "STOCK_BELOW_MIN";
    public static final String CODE_ABOVE_MAX = "STOCK_ABOVE_MAX";
    public static final String CODE_REQUIRE_LEVEL = "STOCK_REQUIRE_LEVEL_NOT_MET";
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private static void validateTaskScope(ValidationContext ctx, Constraint constraint, ConstraintScope scope, String path) {
        String kind = scope.kind();
        if (!ConstraintScope.ALL.equals(kind) && !"task".equals(kind) && !"taskType".equals(kind)
                && !"tag".equals(kind)) {
            ctx.error("PARAMS_INVALID", path + ".kind", "taskScope.kind must be all, task, taskType, or tag");
            return;
        }
        if (("task".equals(kind) || "taskType".equals(kind) || "tag".equals(kind))
                && (scope.value() == null || scope.value().isBlank())) {
            ctx.error("PARAMS_INVALID", path + ".value", "taskScope.value is required for this kind");
            return;
        }
        if (ctx.index().resolveTasks(scope).length == 0) {
            ctx.error("PARAMS_INVALID", path, "taskScope must select at least one task");
        }
    }

    private static long taskCount(ValidationContext ctx, StockBalanceParams.Movement movement) {
        if (movement.taskScope() == null) {
            return 0;
        }
        String kind = movement.taskScope().kind();
        if (!ConstraintScope.ALL.equals(kind) && !"task".equals(kind) && !"taskType".equals(kind)
                && !"tag".equals(kind)) {
            return 0;
        }
        return ctx.index().resolveTasks(movement.taskScope()).length;
    }

    private static BigInteger nonNegative(Long value) {
        return value == null || value < 0 ? BigInteger.ZERO : BigInteger.valueOf(value);
    }

    private static long multiply(long left, long right) {
        if (left == 0 || right == 0) {
            return 0;
        }
        return left > Long.MAX_VALUE / right ? Long.MAX_VALUE : left * right;
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public Class<?> paramsType() {
        return StockBalanceParams.class;
    }

    @Override
    public Set<IEnumEnforcement.Types> supportedEnforcements() {
        return FamilySupport.ALL_ENFORCEMENTS;
    }

    @Override
    public String descriptionKey() {
        return "plan.constraint.stock_balance.description";
    }

    @Override
    public List<String> paramsHint() {
        return List.of("stockId", "initial", "min", "max", "movements", "supplies");
    }

    @Override
    public ScopeKind scopeKind() {
        return ScopeKind.NONE;
    }

    @Override
    public void validate(ValidationContext ctx, Constraint constraint, Object params) {
        if (!(params instanceof StockBalanceParams p)) {
            return;
        }
        String base = FamilySupport.path(ctx, constraint, "params");
        if (p.stockId() == null || p.stockId().isBlank()) {
            ctx.error("PARAMS_INVALID", base + ".stockId", "params.stockId must be a non-blank identifier");
        }
        if (p.initial() == null || p.initial() < 0) {
            ctx.error("PARAMS_INVALID", base + ".initial", "params.initial must be >= 0");
        }
        if (p.min() != null && p.min() < 0) {
            ctx.error("PARAMS_INVALID", base + ".min", "params.min must be >= 0");
        }
        if (p.max() != null && p.max() < 0) {
            ctx.error("PARAMS_INVALID", base + ".max", "params.max must be >= 0");
        }
        if (p.min() != null && p.max() != null && p.min() > p.max()) {
            ctx.error("PARAMS_INVALID", base + ".min", "params.min must be <= params.max");
        }
        if (p.initial() != null && p.min() != null && p.initial() < p.min()) {
            ctx.error("PARAMS_INVALID", base + ".initial", "params.initial must be >= params.min");
        }
        if (p.initial() != null && p.max() != null && p.initial() > p.max()) {
            ctx.error("PARAMS_INVALID", base + ".initial", "params.initial must be <= params.max");
        }

        BigInteger positiveTotal = nonNegative(p.initial());
        BigInteger negativeTotal = BigInteger.ZERO;
        BigInteger magnitude = nonNegative(p.initial()).add(nonNegative(p.min())).add(nonNegative(p.max()));
        if (p.supplies() != null) {
            for (int i = 0; i < p.supplies().size(); i++) {
                StockBalanceParams.Supply supply = p.supplies().get(i);
                String path = base + ".supplies[" + i + "]";
                if (supply == null) {
                    ctx.error("PARAMS_INVALID", path, "supply must not be null");
                    continue;
                }
                if (supply.at() == null) {
                    ctx.error("PARAMS_INVALID", path + ".at", "supply.at is required");
                } else {
                    ctx.tick(supply.at(), path + ".at");
                }
                if (supply.quantity() == null || supply.quantity() <= 0) {
                    ctx.error("PARAMS_INVALID", path + ".quantity", "supply.quantity must be > 0");
                } else {
                    BigInteger quantity = BigInteger.valueOf(supply.quantity());
                    positiveTotal = positiveTotal.add(quantity);
                    magnitude = magnitude.add(quantity);
                }
            }
        }

        if (p.movements() != null) {
            for (int i = 0; i < p.movements().size(); i++) {
                StockBalanceParams.Movement movement = p.movements().get(i);
                String path = base + ".movements[" + i + "]";
                if (movement == null) {
                    ctx.error("PARAMS_INVALID", path, "movement must not be null");
                    continue;
                }
                if (movement.taskScope() == null) {
                    ctx.error("PARAMS_INVALID", path + ".taskScope", "movement.taskScope is required");
                } else {
                    validateTaskScope(ctx, constraint, movement.taskScope(), path + ".taskScope");
                }
                if (movement.quantity() == null || movement.quantity() <= 0) {
                    ctx.error("PARAMS_INVALID", path + ".quantity", "movement.quantity must be > 0");
                } else {
                    BigInteger quantity = BigInteger.valueOf(movement.quantity());
                    BigInteger scopedQuantity = quantity.multiply(BigInteger.valueOf(taskCount(ctx, movement)));
                    magnitude = magnitude.add(scopedQuantity);
                    if (movement.kind() == StockBalanceParams.Kind.PRODUCE) {
                        positiveTotal = positiveTotal.add(scopedQuantity);
                    } else if (movement.kind() == StockBalanceParams.Kind.CONSUME) {
                        negativeTotal = negativeTotal.add(scopedQuantity);
                    }
                }
                if (movement.timing() == null) {
                    ctx.error("PARAMS_INVALID", path + ".timing", "movement.timing is required");
                }
                if (movement.kind() == null) {
                    ctx.error("PARAMS_INVALID", path + ".kind", "movement.kind is required");
                } else if (movement.kind() == StockBalanceParams.Kind.REQUIRE_LEVEL
                        && movement.quantity() != null && movement.quantity() > 0
                        && p.max() != null && movement.quantity() > p.max()) {
                    ctx.error("PARAMS_INVALID", path + ".quantity",
                            "REQUIRE_LEVEL quantity must not exceed params.max");
                }
            }
        }
        if (positiveTotal.compareTo(LONG_MAX) > 0 || negativeTotal.compareTo(LONG_MAX) > 0
                || magnitude.compareTo(LONG_MAX) > 0) {
            ctx.error("PARAMS_INVALID", base, "stock quantities exceed the supported 64-bit arithmetic range");
        }
    }

    @Override
    public ModelCost estimate(CandidateIndexView index, Constraint constraint, Object params) {
        if (!(params instanceof StockBalanceParams p)) {
            return ModelCost.ZERO;
        }
        List<StockBalanceSupport.MovementTask> tasks = StockBalanceSupport.movementTasks(index, p);
        long ticks = StockBalanceSupport.eventTicks(index, p, tasks).length;
        long bounds = 1 + (p.max() == null ? 0 : 1);
        long requirementCount = tasks.stream()
                .filter(task -> task.movement().kind() == StockBalanceParams.Kind.REQUIRE_LEVEL).count();
        // A movement only creates literals inside its own event range, not at every tick of the model.
        long activeTicks = 0;
        for (StockBalanceSupport.MovementTask task : tasks) {
            long width = (long) task.range().maximum() - task.range().minimum() + 1;
            activeTicks += Math.max(1, Math.min(ticks, width));
        }
        long boolVars = multiply(activeTicks, 4);
        long intVars = multiply(ticks, bounds + 1 + Math.min(requirementCount, 1));
        long constraints = multiply(activeTicks, 7) + multiply(ticks, bounds + 1);
        return new ModelCost(boolVars, intVars, constraints, 0, 0, 0);
    }

    @Override
    public ConstraintChecker checker() {
        return new Checker();
    }

    static final class Checker implements ConstraintChecker {
        private static int movementTick(CandidateIndexView index, SolutionView solution,
                                        StockBalanceSupport.MovementTask movementTask) {
            return movementTask.movement().timing() == StockBalanceParams.Timing.START
                    ? solution.start(movementTask.task()) : solution.end(movementTask.task());
        }

        private static void checkBounds(StockBalanceParams params, int tick, long stock, ViolationSink sink) {
            long min = params.min() == null ? 0 : params.min();
            if (stock < min) {
                sink.violation(null, null, CODE_BELOW_MIN,
                        "stock " + params.stockId() + " is below min " + min + " at tick " + tick,
                        difference(min, stock));
            }
            if (params.max() != null && stock > params.max()) {
                sink.violation(null, null, CODE_ABOVE_MAX,
                        "stock " + params.stockId() + " exceeds max " + params.max() + " at tick " + tick,
                        difference(stock, params.max()));
            }
        }

        private static long difference(long greater, long lesser) {
            BigInteger difference = BigInteger.valueOf(greater).subtract(BigInteger.valueOf(lesser));
            return difference.min(LONG_MAX).longValue();
        }

        @Override
        public void check(CheckContext ctx, Constraint constraint, Object params, ViolationSink sink) {
            if (!(params instanceof StockBalanceParams p) || p.initial() == null) {
                return;
            }
            CandidateIndexView index = ctx.index();
            SolutionView solution = ctx.solution();
            List<StockBalanceSupport.MovementTask> movements = StockBalanceSupport.movementTasks(index, p);
            java.util.TreeSet<Integer> eventTicks = new java.util.TreeSet<>();
            eventTicks.add(0);
            if (p.supplies() != null) {
                for (StockBalanceParams.Supply supply : p.supplies()) {
                    if (supply != null && supply.at() != null && supply.quantity() != null) {
                        eventTicks.add(index.horizon().floorTick(supply.at()));
                    }
                }
            }
            for (StockBalanceSupport.MovementTask movementTask : movements) {
                if (solution.selected(movementTask.task())) {
                    eventTicks.add(movementTick(index, solution, movementTask));
                }
            }
            long stock = p.initial();
            int supplyIndex = 0;
            List<StockBalanceParams.Supply> supplies = p.supplies() == null ? List.of() : p.supplies().stream()
                    .filter(supply -> supply != null && supply.at() != null && supply.quantity() != null)
                    .sorted((left, right) -> left.at().compareTo(right.at())).toList();
            for (int tick : eventTicks) {
                while (supplyIndex < supplies.size()
                        && index.horizon().floorTick(supplies.get(supplyIndex).at()) <= tick) {
                    stock += supplies.get(supplyIndex++).quantity();
                }
                for (StockBalanceSupport.MovementTask movementTask : movements) {
                    if (!solution.selected(movementTask.task())) {
                        continue;
                    }
                    int eventTick = movementTick(index, solution, movementTask);
                    if (eventTick != tick) {
                        continue;
                    }
                    StockBalanceParams.Movement movement = movementTask.movement();
                    if (movement.kind() == StockBalanceParams.Kind.PRODUCE) {
                        stock += movement.quantity();
                    } else if (movement.kind() == StockBalanceParams.Kind.CONSUME) {
                        stock -= movement.quantity();
                    }
                }
                checkBounds(p, tick, stock, sink);
                for (StockBalanceSupport.MovementTask movementTask : movements) {
                    StockBalanceParams.Movement movement = movementTask.movement();
                    if (movement.kind() == StockBalanceParams.Kind.REQUIRE_LEVEL
                            && solution.selected(movementTask.task())
                            && movementTick(index, solution, movementTask) == tick
                            && stock < movement.quantity()) {
                        long measure = difference(movement.quantity(), stock);
                        sink.violation(index.taskId(movementTask.task()), null, CODE_REQUIRE_LEVEL,
                                "stock " + p.stockId() + " is below required level " + movement.quantity()
                                        + " at tick " + tick, measure);
                    }
                }
            }
        }
    }
}
