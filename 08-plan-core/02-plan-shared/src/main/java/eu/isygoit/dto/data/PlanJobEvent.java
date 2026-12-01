package eu.isygoit.dto.data;

public record PlanJobEvent(
        Long jobId,
        String tenant,
        String code,
        String clientRef,
        String status,
        String resultStatus,
        boolean resultAvailable,
        String errorCode,
        Double objective) {
}
