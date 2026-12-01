package eu.isygoit.dto.response;

import java.util.List;

/**
 * One element of an infeasibility core.
 *
 * @param kind       CONSTRAINT | TASK | RESOURCE | EDGE
 * @param id         id of the constraint / task / resource, or an edge label
 * @param reasonCode NO_ELIGIBLE_RESOURCE, WINDOW_EMPTY, CRITICAL_PATH_TOO_LONG, CAPACITY_EXCEEDED,
 *                   GROUP_CAPACITY_EXCEEDED (a set of interchangeable resources cannot carry the work only they can
 *                   do), PRECEDENCE,
 *                   CALENDAR, REQUIREMENT_COUNT, PIN_CONFLICT, LOCKED_CONFLICT, CONSTRAINT (a catalogue constraint
 *                   is part of the core), HORIZON
 * @param message    human readable detail
 * @param args       values for the message placeholders
 * @param related    request entities related to this core item
 */
public record CoreItem(
        String kind,
        String id,
        String reasonCode,
        String message,
        List<String> args,
        List<EntityRef> related) {

    public CoreItem(String kind, String id, String reasonCode, String message) {
        this(kind, id, reasonCode, message, List.of(), List.of());
    }

    public CoreItem {
        args = args == null ? List.of() : List.copyOf(args);
        related = related == null ? List.of() : List.copyOf(related);
    }
}
