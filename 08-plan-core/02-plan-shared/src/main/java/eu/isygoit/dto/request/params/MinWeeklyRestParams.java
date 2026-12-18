package eu.isygoit.dto.request.params;

/**
 * Params of {@code min_weekly_rest}: a resource must have one continuous rest window of at least
 * {@code minRestTicks} in each complete calendar week.
 *
 * @param minRestTicks minimum weekly rest duration in horizon ticks
 */
public record MinWeeklyRestParams(int minRestTicks) {
}
