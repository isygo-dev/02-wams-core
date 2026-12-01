package eu.isygoit.mapper;

import eu.isygoit.dto.data.PlanJobDto;
import eu.isygoit.model.PlanJob;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.NullValueCheckStrategy;

/**
 * Mapper for {@link PlanJob} ↔ {@link PlanJobDto}.
 * <p>
 * The full DTO carries typed payloads, which are loaded explicitly by the service only when requested. The entity
 * stores lifecycle metadata only.
 * <p>
 * In the DTO → entity direction only the {@code id} is taken (needed by the inherited batch delete); every other
 * field is owned by the job lifecycle and ignored.
 */
@Mapper(nullValueCheckStrategy = NullValueCheckStrategy.ALWAYS, componentModel = "spring")
public interface PlanJobMapper extends EntityMapper<PlanJob, PlanJobDto> {

    @Override
    @Mapping(target = "request", ignore = true)
    @Mapping(target = "result", ignore = true)
    @Mapping(target = "diagnostics", ignore = true)
    PlanJobDto entityToDto(PlanJob object);

    @Override
    @Mapping(target = "code", ignore = true)
    @Mapping(target = "tenant", ignore = true)
    @Mapping(target = "clientRef", ignore = true)
    @Mapping(target = "scenarioId", ignore = true)
    @Mapping(target = "profile", ignore = true)
    @Mapping(target = "engine", ignore = true)
    @Mapping(target = "status", ignore = true)
    @Mapping(target = "submittedAt", ignore = true)
    @Mapping(target = "startedAt", ignore = true)
    @Mapping(target = "dispatchedAt", ignore = true)
    @Mapping(target = "dispatchAttempts", ignore = true)
    @Mapping(target = "completedAt", ignore = true)
    @Mapping(target = "errorCode", ignore = true)
    @Mapping(target = "message", ignore = true)
    @Mapping(target = "resultStatus", ignore = true)
    @Mapping(target = "objective", ignore = true)
    @Mapping(target = "attempt", ignore = true)
    @Mapping(target = "maxTimeSeconds", ignore = true)
    @Mapping(target = "version", ignore = true)
    @Mapping(target = "createDate", ignore = true)
    @Mapping(target = "createdBy", ignore = true)
    @Mapping(target = "updateDate", ignore = true)
    @Mapping(target = "updatedBy", ignore = true)
    PlanJob dtoToEntity(PlanJobDto object);
}
