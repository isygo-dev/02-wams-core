package eu.isygoit.mapper;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.isygoit.dto.data.PlanJobDto;
import eu.isygoit.dto.data.PlanJobMinDto;
import eu.isygoit.dto.request.PlanningMeta;
import eu.isygoit.dto.request.PlanningRequest;
import eu.isygoit.enums.IEnumJobStatusCode;
import eu.isygoit.model.PlanJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The mappers preserve lightweight lifecycle metadata and never load payloads. JSON conversion remains available
 * explicitly through {@link PlanJobJsonConverter}.
 */
class PlanJobMapperTest {

    private PlanJobJsonConverter converter;
    private PlanJobMapper mapper;
    private PlanJobMinMapper minMapper;

    private static PlanningRequest request() {
        return new PlanningRequest(new PlanningMeta("ref-1", "1", "school", "en", "UTC"),
                null, null, null, null, null, null, null, null, null, null, null);
    }

    @BeforeEach
    void setUp() {
        converter = new PlanJobJsonConverter(new ObjectMapper().findAndRegisterModules());
        mapper = new PlanJobMapperImpl();
        minMapper = new PlanJobMinMapperImpl();
    }

    private PlanJob job() {
        return PlanJob.builder()
                .id(7L).code("PLN-000007").tenant("acme").clientRef("ref-1").engine("cpsat")
                .status(IEnumJobStatusCode.Types.SUCCEEDED)
                .submittedAt(Instant.parse("2026-01-01T10:00:00Z"))
                .startedAt(Instant.parse("2026-01-01T10:00:05Z"))
                .completedAt(Instant.parse("2026-01-01T10:00:30Z"))
                .errorCode("E1").message("done")
                .build();
    }

    @Test
    void entityToDto_mapsMetadataAndLeavesPayloadsOmitted() {
        PlanJobDto dto = mapper.entityToDto(job());

        assertEquals(7L, dto.getId());
        assertEquals("PLN-000007", dto.getCode());
        assertEquals("acme", dto.getTenant());
        assertEquals("cpsat", dto.getEngine());
        assertEquals(IEnumJobStatusCode.Types.SUCCEEDED, dto.getStatus());
        assertEquals("done", dto.getMessage());
        assertNull(dto.getRequest());
        assertNull(dto.getResult());
        assertNull(dto.getDiagnostics());
    }

    @Test
    void entityToDto_isNullSafe() {
        assertNull(mapper.entityToDto(null));
        PlanJobDto dto = mapper.entityToDto(PlanJob.builder().id(1L).code("C").build());
        assertNull(dto.getRequest());
        assertNull(dto.getResult());
        assertNull(dto.getDiagnostics());
    }

    @Test
    void converter_roundTripsAndIsNullSafe() {
        String json = converter.requestToJson(request());
        assertEquals(request(), converter.requestFromJson(json));
        assertNull(converter.requestToJson(null));
        assertNull(converter.requestFromJson(null));
        assertNull(converter.resultToJson(null));
        assertNull(converter.resultFromJson(null));
        assertNull(converter.diagnosticsToJson(null));
        assertNull(converter.diagnosticsFromJson(null));
    }

    @Test
    void dtoToEntity_takesOnlyTheIdAndIgnoresServerManagedFields() {
        PlanJobDto dto = PlanJobDto.builder()
                .id(9L).code("HACK").tenant("other-tenant").clientRef("x").engine("e")
                .status(IEnumJobStatusCode.Types.CANCELLED)
                .submittedAt(Instant.now()).errorCode("X").message("m")
                .request(request())
                .build();

        PlanJob entity = mapper.dtoToEntity(dto);

        assertEquals(9L, entity.getId());
        assertNull(entity.getCode());
        assertNull(entity.getTenant());
        assertNull(entity.getClientRef());
        assertNull(entity.getEngine());
        assertNull(entity.getStatus());
        assertNull(entity.getSubmittedAt());
        assertNull(entity.getErrorCode());
        assertNull(entity.getMessage());
        assertNull(mapper.dtoToEntity(null));
    }

    @Test
    void minMapperMapsOnlyLightweightLifecycleFields() {
        PlanJob withGarbage = job();

        PlanJobMinDto dto = minMapper.entityToDto(withGarbage);

        assertEquals(7L, dto.getId());
        assertEquals("PLN-000007", dto.getCode());
        assertEquals(IEnumJobStatusCode.Types.SUCCEEDED, dto.getStatus());
        assertEquals(PlanJobMinDto.class, dto.getClass(), "min mapper produces the lightweight dto");

        PlanJob back = minMapper.dtoToEntity(dto);
        assertEquals(7L, back.getId());
        assertNull(back.getTenant());
        assertNull(minMapper.entityToDto(null));
    }
}
