package eu.isygoit.dto.request.params;

/**
 * Params of {@code same_presence}: the tasks of a group are either ALL selected or ALL unselected. A group is formed by
 * the tasks sharing the same task tag among the tags starting with {@code groupByTagPrefix}, or, without prefix, by the
 * scope itself (one group, {@code kind=tag} typically). Groups of fewer than two tasks are ignored.
 * Only the selection is linked, not the times: tasks of a group that must run together need identical fixed
 * windows (release, deadline, duration) or explicit precedence constraints.
 * <pre>{@code
 * { "groupByTagPrefix": "run-" }
 * }</pre>
 *
 * @param groupByTagPrefix tag prefix defining the groups (null when the scope is a tag)
 */
public record SamePresenceParams(String groupByTagPrefix) {
}
