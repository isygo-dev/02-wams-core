package eu.isygoit.dto.request.params;

/**
 * What a "load" counts: the summed duration of the tasks of a resource ({@link #TICKS}), their number
 * ({@link #COUNT}), or their duration net of the task breaks ({@link #NET_TICKS}, {@link #NET_TICKS_SPLIT}).
 * Tasks without breaks give the same load for TICKS, NET_TICKS and NET_TICKS_SPLIT.
 */
public enum LoadMetric {
    /**
     * Sum of task durations in ticks.
     */
    TICKS,
    /**
     * Number of tasks.
     */
    COUNT,
    /**
     * Sum of task durations in ticks minus the task breaks; each task is counted in the period where it starts.
     */
    NET_TICKS,
    /**
     * Like {@link #NET_TICKS}, but a task with a FIXED start is split between the periods it overlaps (worked time
     * of each period, breaks removed exactly where they fall). Tasks with a variable start are counted in the period
     * where they start, as with NET_TICKS.
     */
    NET_TICKS_SPLIT
}
