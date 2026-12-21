package eu.isygoit.dto.request.params;

import java.time.Instant;

/**
 * Params of {@code cumulative_target}: every selected task of the scope that lies inside the window
 * {@code [windowStart, deadline]} (starts at or after {@code windowStart} and ends at or before {@code deadline}; an
 * absent bound is open) contributes {@code quantityPerTask} units. The total must reach {@code target} (lower bound)
 * and must not exceed {@code cap} (upper bound). At least one of {@code target} and {@code cap} is required; to treat
 * them with different strength (for example a relaxable target and a hard cap) declare two constraints.
 * <p>
 * Violation measure (SOFT / RELAXABLE): the missing units for {@code target}, the excess units for {@code cap}.
 * <pre>{@code
 * { "quantityPerTask": 120, "target": 2000, "cap": 2400,
 *   "windowStart": "2026-01-05T00:00:00Z", "deadline": "2026-01-11T23:59:00Z" }
 * }</pre>
 *
 * @param quantityPerTask units produced by each selected task, {@code >= 1}
 * @param target          minimum total, {@code >= 0}, may be null
 * @param cap             maximum total, {@code >= 0}, may be null
 * @param windowStart     earliest start counted, tick-aligned, may be null
 * @param deadline        latest end counted, tick-aligned, may be null
 */
public record CumulativeTargetParams(Long quantityPerTask, Long target, Long cap, Instant windowStart,
                                     Instant deadline) {
}
