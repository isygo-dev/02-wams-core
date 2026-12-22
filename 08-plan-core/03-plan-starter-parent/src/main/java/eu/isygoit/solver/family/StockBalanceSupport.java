package eu.isygoit.solver.family;

import eu.isygoit.dto.request.params.StockBalanceParams;
import eu.isygoit.solver.spi.CandidateIndexView;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Shared event-domain calculations used by the stock-balance model and checker.
 */
public final class StockBalanceSupport {

    private StockBalanceSupport() {
    }

    public static List<MovementTask> movementTasks(CandidateIndexView index, StockBalanceParams params) {
        List<MovementTask> result = new ArrayList<>();
        if (params == null || params.movements() == null) {
            return result;
        }
        for (StockBalanceParams.Movement movement : params.movements()) {
            if (movement == null || movement.taskScope() == null || movement.timing() == null || movement.kind() == null) {
                continue;
            }
            for (int task : index.resolveTasks(movement.taskScope())) {
                result.add(new MovementTask(movement, task, eventRange(index, movement.timing(), task)));
            }
        }
        return result;
    }

    public static EventRange eventRange(CandidateIndexView index, StockBalanceParams.Timing timing, int task) {
        int earliestStart = index.estStart(task);
        int latestStart = index.lstStart(task);
        if (earliestStart > latestStart) {
            return new EventRange(1, 0);
        }
        if (timing == StockBalanceParams.Timing.START) {
            return new EventRange(earliestStart, latestStart);
        }
        int minimumDuration = Integer.MAX_VALUE;
        int maximumDuration = Integer.MIN_VALUE;
        for (int candidate = index.candidateBegin(task); candidate < index.candidateEnd(task); candidate++) {
            int duration = index.candidateDuration(candidate);
            minimumDuration = Math.min(minimumDuration, duration);
            maximumDuration = Math.max(maximumDuration, duration);
        }
        if (minimumDuration == Integer.MAX_VALUE) {
            minimumDuration = index.duration(task);
            maximumDuration = minimumDuration;
        }
        return new EventRange(saturatingAdd(earliestStart, minimumDuration),
                saturatingAdd(latestStart, maximumDuration));
    }

    /**
     * Returns sorted ticks at which the stock can change or a requirement can be checked.
     */
    public static int[] eventTicks(CandidateIndexView index, StockBalanceParams params, List<MovementTask> tasks) {
        int horizon = (int) index.horizon().horizonTicks();
        BitSet ticks = new BitSet();
        ticks.set(0);
        if (params.supplies() != null) {
            for (StockBalanceParams.Supply supply : params.supplies()) {
                if (supply == null || supply.at() == null || supply.quantity() == null
                        || supply.at().isBefore(index.horizon().start()) || supply.at().isAfter(index.horizon().end())) {
                    continue;
                }
                long tick = index.horizon().floorTick(supply.at());
                if (tick >= 0 && tick <= horizon) {
                    ticks.set((int) tick);
                }
            }
        }
        for (MovementTask task : tasks) {
            EventRange range = task.range();
            if (range.minimum() > range.maximum()) {
                continue;
            }
            int from = Math.max(0, range.minimum());
            int to = Math.min(horizon, range.maximum());
            if (from <= to) {
                ticks.set(from, to + 1);
            }
        }
        return ticks.stream().toArray();
    }

    private static int saturatingAdd(int left, int right) {
        long result = (long) left + right;
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, result));
    }

    /**
     * Possible event tick range, conservatively derived from the pruned start domain and candidate durations.
     */
    public record EventRange(int minimum, int maximum) {
    }

    /**
     * One movement expanded to the tasks selected by its task scope.
     */
    public record MovementTask(StockBalanceParams.Movement movement, int task, EventRange range) {
    }
}
