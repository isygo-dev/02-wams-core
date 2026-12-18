package eu.isygoit.dto.request;

/**
 * A non-working interval inside a task: the resource stays held (the task still blocks it and counts for rest and
 * overlap rules) but the interval does not count as load for the net load metrics
 * ({@code NET_TICKS}, {@code NET_TICKS_SPLIT}).
 *
 * @param offsetTicks ticks from the task start to the start of the break, {@code >= 0}
 * @param lengthTicks length of the break in ticks, {@code > 0}; the break must end inside the task duration
 */
public record TaskBreak(int offsetTicks, int lengthTicks) {
}
