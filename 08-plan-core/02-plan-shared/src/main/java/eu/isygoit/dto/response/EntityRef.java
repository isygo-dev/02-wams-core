package eu.isygoit.dto.response;

/**
 * Reference to a request entity involved in a diagnostic.
 *
 * @param kind entity kind such as TASK, RESOURCE or CONSTRAINT
 * @param id   stable identifier in the planning request
 */
public record EntityRef(String kind, String id) {
}
