package eu.isygoit.dto.data;

import eu.isygoit.enums.IEnumJobStatusCode;

import java.time.Instant;

public record PlanJobStatusDto(
        Long id,
        String code,
        IEnumJobStatusCode.Types status,
        String engine,
        Instant submittedAt,
        Instant startedAt,
        Instant completedAt,
        String errorCode,
        String message,
        boolean resultAvailable,
        String resultStatus,
        Double objective,
        Progress progress,
        int attempt) {

    public record Progress(
            String phase,
            int tier,
            int solutions,
            Double objective,
            Double bound,
            Double gap,
            long elapsedMs) {
    }
}
