package eu.isygoit.controller;

/**
 * Who calls and from where (tenant, principal, client IP, administrator flag), read once from the request context.
 */
public record KeyAccessContext(String tenant, String principal, String ip, boolean admin) {
}
