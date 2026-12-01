package eu.isygoit.dto.response;

import java.util.List;

/**
 * An optional task that was not selected.
 *
 * @param taskId       the task
 * @param reasonCode   NO_ELIGIBLE_RESOURCE | PREDECESSOR_NOT_SELECTED | OUTSIDE_WINDOW | NOT_SELECTED
 * @param reason       human text (English; the UI localises by reasonCode)
 * @param suggestion   what could change the outcome
 * @param forgonePrize effective prize of the task
 * @param related      request entities related to the unassigned task
 */
public record UnassignedTask(
        String taskId,
        String reasonCode,
        String reason,
        String suggestion,
        long forgonePrize,
        List<EntityRef> related) {

    public UnassignedTask(String taskId, String reasonCode, String reason, String suggestion, long forgonePrize) {
        this(taskId, reasonCode, reason, suggestion, forgonePrize, List.of());
    }

    public UnassignedTask {
        related = related == null ? List.of() : List.copyOf(related);
    }
}
