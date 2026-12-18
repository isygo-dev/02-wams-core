package eu.isygoit.solver.objective;

import eu.isygoit.dto.request.params.LoadMetric;
import eu.isygoit.solver.spi.CandidateIndexView;

/**
 * Load values of a task for every {@link LoadMetric}, in one place so that the CP-SAT model, the objectives and the
 * checkers always agree. Tasks without breaks give the same value for TICKS, NET_TICKS and NET_TICKS_SPLIT, so
 * requests that do not use breaks (e.g. school timetables) are unaffected.
 * Stateless static helpers; thread-safe.
 */
public final class NetLoad {

    private NetLoad() {
    }

    /**
     * @return {@code true} for the metrics that remove task breaks from the load
     */
    public static boolean isNet(LoadMetric metric) {
        return metric == LoadMetric.NET_TICKS || metric == LoadMetric.NET_TICKS_SPLIT;
    }

    /**
     * Load of a whole task execution of {@code duration} ticks: 1 for COUNT, the duration minus the breaks for the
     * net metrics, the duration otherwise.
     */
    public static long taskLoad(CandidateIndexView index, int task, long duration, LoadMetric metric) {
        if (metric == LoadMetric.COUNT) {
            return 1L;
        }
        if (isNet(metric)) {
            return Math.max(0L, duration - breakOverlap(index.taskBreaks(task), 0, 0, duration));
        }
        return duration;
    }

    /**
     * Worked ticks of a task that starts at {@code start} and lasts {@code duration} ticks inside the window
     * {@code [from, to)}: the overlap with the window minus the part of the breaks inside it.
     */
    public static long workedTicksInWindow(CandidateIndexView index, int task, long start, long duration, long from,
                                           long to) {
        long lo = Math.max(start, from);
        long hi = Math.min(start + duration, to);
        if (hi <= lo) {
            return 0L;
        }
        return Math.max(0L, (hi - lo) - breakOverlap(index.taskBreaks(task), start, lo, hi));
    }

    /**
     * Ticks of the breaks (offsets relative to {@code taskStart}) that fall inside {@code [from, to)}.
     */
    private static long breakOverlap(int[] breaks, long taskStart, long from, long to) {
        long total = 0;
        for (int i = 0; i + 1 < breaks.length; i += 2) {
            long breakStart = taskStart + breaks[i];
            long lo = Math.max(breakStart, from);
            long hi = Math.min(breakStart + breaks[i + 1], to);
            if (hi > lo) {
                total += hi - lo;
            }
        }
        return total;
    }
}
