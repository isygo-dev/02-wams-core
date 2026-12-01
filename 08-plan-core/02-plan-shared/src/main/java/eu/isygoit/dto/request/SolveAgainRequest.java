package eu.isygoit.dto.request;

import eu.isygoit.util.CollectionCopies;

import java.util.List;

/**
 * Options for creating a new job from a stored planning request and a previous solution.
 *
 * @param profile           optional caller-defined profile label; metadata only
 * @param maxTimeSeconds    optional solve budget override
 * @param seedFrom          optional tenant-owned job to use as the warm-start source; defaults to the path job
 * @param lockedAssignments optional assignments to freeze in the new solve
 */
public record SolveAgainRequest(
        String profile,
        Integer maxTimeSeconds,
        Long seedFrom,
        List<InitialAssignment> lockedAssignments,
        String clientRef) {

    public SolveAgainRequest(String profile, Integer maxTimeSeconds, Long seedFrom,
                             List<InitialAssignment> lockedAssignments) {
        this(profile, maxTimeSeconds, seedFrom, lockedAssignments, null);
    }

    public SolveAgainRequest {
        lockedAssignments = CollectionCopies.list(lockedAssignments);
    }
}
