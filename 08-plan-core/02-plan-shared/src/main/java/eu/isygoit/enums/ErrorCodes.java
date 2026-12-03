package eu.isygoit.enums;

import java.util.Arrays;
import java.util.Optional;

/**
 * Stable functional error codes returned by Plan APIs or embedded in diagnostics.
 *
 * <p>Codes are wire values: do not rename them when changing their message text. User-facing
 * translations use {@code plan.error.<code>} or {@code plan.warning.<code>} with underscores
 * converted to dots.
 */
public enum ErrorCodes {
    INVALID_REQUEST,
    INTERNAL_ERROR,
    LIMIT_EXCEEDED,
    JOB_NOT_FOUND,
    SOLVER_BUSY,
    SOLVER_UNAVAILABLE,
    JOB_QUEUE_UNAVAILABLE,
    TENANT_REQUIRED,
    INVALID_MAX_TIME_SECONDS,
    SOLVE_AGAIN_SEED_RESULT_REQUIRED,
    INVALID_LOCKED_ASSIGNMENTS,
    INVALID_PROFILE,
    INVALID_STORED_REQUEST,
    INVALID_EXPORT_FORMAT,
    UNSUPPORTED_EXPORT_FORMAT,
    INVALID_EXPORT_SECTION,
    INVALID_PAYLOAD_INCLUDE,
    INVALID_LOG_LIMIT,
    INVALID_LOG_RANGE,
    INVALID_JOB_LIMIT,
    CLIENT_REF_MISMATCH,
    SCENARIO_BASE_REQUEST_REQUIRED,
    INVALID_SCENARIO_NAME,
    INVALID_HORIZON,
    DURATION_REQUIRED,
    PRECEDENCE_CYCLE,
    ENGINE_UNSUPPORTED_FEATURE,
    ENGINE_UNSUPPORTED_CONSTRAINT,
    ENGINE_UNSUPPORTED_ENFORCEMENT,
    ENGINE_UNSUPPORTED_OBJECTIVE,
    OVERLAPPING_SLOTS,
    INVALID_SOLVER_MODEL,
    PAIRWISE_TOO_LARGE,
    SOLUTION_INVALID_TASK_UNKNOWN,
    SOLUTION_INVALID_TASK_DUPLICATE,
    SOLUTION_INVALID_SLOT_UNKNOWN,
    SOLUTION_INVALID_RESOURCE_UNKNOWN,
    CALENDAR_ROUNDED,
    CALENDAR_CLIPPED,
    ENGINE_FALLBACK,
    HINT_OUT_OF_DOMAIN,
    NO_ELIGIBLE_RESOURCE,
    OUTSIDE_WINDOW,
    PREDECESSOR_NOT_SELECTED,
    NOT_SELECTED;

    public static Optional<ErrorCodes> find(String code) {
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(value -> value.name().equals(code.trim()))
                .findFirst();
    }

    public String code() {
        return name();
    }
}
