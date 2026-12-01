package eu.isygoit.dto.data;

import eu.isygoit.dto.request.PlanningRequest;

/**
 * Creates a named scenario using a base request whose canonical hash anchors scenario lineage.
 */
public record PlanScenarioCreateRequest(String name, Long parentScenarioId, PlanningRequest baseRequest) {
}
