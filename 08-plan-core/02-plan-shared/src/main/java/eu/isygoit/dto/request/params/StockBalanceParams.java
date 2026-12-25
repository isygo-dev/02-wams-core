package eu.isygoit.dto.request.params;

import eu.isygoit.dto.request.ConstraintScope;

import java.time.Instant;
import java.util.List;

/**
 * Params of {@code stock_balance}: the stock at each event tick equals the initial level plus supplies and selected
 * task movements that have occurred by that tick. A missing {@code min} is 0 (a stock is never negative), a missing
 * {@code max} is open; {@code REQUIRE_LEVEL} checks the level at its task event without changing it.
 */
public record StockBalanceParams(String stockId, Long initial, Long min, Long max, List<Movement> movements,
                                 List<Supply> supplies) {

    /**
     * Task event used to timestamp a movement.
     */
    public enum Timing {
        START,
        END
    }

    /**
     * Effect of a task event on the stock level.
     */
    public enum Kind {
        PRODUCE,
        CONSUME,
        REQUIRE_LEVEL
    }

    /**
     * A fixed supply delivered at an aligned instant in the planning horizon.
     */
    public record Supply(Instant at, Long quantity) {
    }

    /**
     * A task-scoped stock movement.
     */
    public record Movement(ConstraintScope taskScope, Long quantity, Timing timing, Kind kind) {
    }
}
