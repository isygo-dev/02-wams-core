package eu.isygoit.dto.response;

import eu.isygoit.util.CollectionCopies;

import java.util.List;

/**
 * Differences between two tenant-owned planning job results.
 */
public record ScenarioComparison(
        Long leftJobId,
        Long rightJobId,
        List<Assignment> added,
        List<Assignment> removed,
        List<AssignmentChange> moved,
        List<TierDelta> tierDeltas,
        int unplannedTaskDelta,
        int constraintViolationDelta) {

    public ScenarioComparison {
        added = CollectionCopies.list(added);
        removed = CollectionCopies.list(removed);
        moved = CollectionCopies.list(moved);
        tierDeltas = CollectionCopies.list(tierDeltas);
    }

    public record AssignmentChange(String taskId, Assignment before, Assignment after) {
    }

    /**
     * Delta is right minus left in the minimized internal objective scale.
     */
    public record TierDelta(int tier, Long leftValue, Long rightValue, Long delta) {
    }
}
