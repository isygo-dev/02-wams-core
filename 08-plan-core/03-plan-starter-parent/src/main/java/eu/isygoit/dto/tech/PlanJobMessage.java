package eu.isygoit.dto.tech;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Kafka message published on the plan-jobs topic: a small pointer to a persisted planning job. The planning request
 * itself is never put on the wire; the worker loads it from the database by {@code jobId}.
 * <p>
 * Wire format: JSON object {@code {"jobId":123,"tenant":"acme","attempt":0}}; the record key is {@code jobId} as a UTF-8 string
 * so a job is always routed to the same partition (and the id can be recovered from the key when the body is
 * unreadable, see the dead-letter handler).
 *
 * @param jobId   the database id (sequence) of the plan job, required
 * @param tenant  the tenant owning the job (informational, may be null)
 * @param attempt the persisted worker run attempt, zero for pre-lease messages
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PlanJobMessage(Long jobId, String tenant, int attempt) {
    public PlanJobMessage {
        if (attempt < 0) {
            throw new IllegalArgumentException("attempt must not be negative");
        }
    }

    public PlanJobMessage(Long jobId, String tenant) {
        this(jobId, tenant, 0);
    }
}
