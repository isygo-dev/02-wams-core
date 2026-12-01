package eu.isygoit.dto.data;

import java.time.LocalDateTime;

public record PlanScenarioDto(
        Long id,
        String code,
        String name,
        String baseRequestHash,
        Long parentScenarioId,
        LocalDateTime createdAt) {
}
