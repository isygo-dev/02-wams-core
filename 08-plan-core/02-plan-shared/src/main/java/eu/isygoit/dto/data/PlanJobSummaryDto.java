package eu.isygoit.dto.data;

import eu.isygoit.dto.response.Metrics;
import eu.isygoit.dto.response.TierValue;
import eu.isygoit.dto.response.UnassignedTask;
import eu.isygoit.enums.IEnumJobStatusCode;
import eu.isygoit.enums.IEnumSolverStatus;
import eu.isygoit.util.CollectionCopies;

import java.util.List;

/**
 * Lightweight result summary for job lists; it deliberately excludes assignment rows.
 */
public record PlanJobSummaryDto(
        Long id,
        String code,
        IEnumJobStatusCode.Types status,
        IEnumSolverStatus.Types resultStatus,
        int assignmentCount,
        List<UnassignedTask> unassignedTasks,
        List<TierValue> tiers,
        Metrics metrics) {

    public PlanJobSummaryDto {
        unassignedTasks = CollectionCopies.list(unassignedTasks);
        tiers = CollectionCopies.list(tiers);
    }

    public int unassignedTaskCount() {
        return unassignedTasks.size();
    }
}
