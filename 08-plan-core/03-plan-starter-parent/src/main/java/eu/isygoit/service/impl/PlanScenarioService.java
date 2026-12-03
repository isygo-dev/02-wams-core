package eu.isygoit.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import eu.isygoit.dto.data.PlanScenarioCreateRequest;
import eu.isygoit.dto.data.PlanScenarioDto;
import eu.isygoit.dto.request.PlanningMeta;
import eu.isygoit.dto.request.PlanningRequest;
import eu.isygoit.exception.InvalidRequestException;
import eu.isygoit.exception.PlanScenarioNotFoundException;
import eu.isygoit.model.PlanJob;
import eu.isygoit.model.PlanScenario;
import eu.isygoit.repository.PlanScenarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional
public class PlanScenarioService {

    private final PlanScenarioRepository repository;
    private final PlanJobService jobService;
    private final ObjectMapper objectMapper;

    private static PlanScenarioDto toDto(PlanScenario scenario) {
        return new PlanScenarioDto(scenario.getId(), scenario.getCode(), scenario.getName(),
                scenario.getBaseRequestHash(), scenario.getParentScenarioId(), scenario.getCreateDate());
    }

    public PlanScenarioDto create(String tenant, PlanScenarioCreateRequest request) {
        TenantScope.requireTenant(tenant);
        if (request == null || request.baseRequest() == null) {
            throw new InvalidRequestException("SCENARIO_BASE_REQUEST_REQUIRED",
                    "A base planning request is required to create a scenario");
        }
        String name = request.name() == null ? "" : request.name().trim();
        if (name.isEmpty() || name.length() > 128) {
            throw new InvalidRequestException("INVALID_SCENARIO_NAME",
                    "Scenario name must contain between 1 and 128 characters");
        }
        if (request.parentScenarioId() != null) {
            getOwned(tenant, request.parentScenarioId());
        }
        PlanScenario scenario = PlanScenario.builder()
                .tenant(tenant)
                .code("SCN-" + UUID.randomUUID())
                .name(name)
                .baseRequestHash(hash(request.baseRequest()))
                .parentScenarioId(request.parentScenarioId())
                .build();
        return toDto(repository.save(scenario));
    }

    @Transactional(readOnly = true)
    public PlanScenarioDto get(String tenant, Long id) {
        return toDto(getOwned(tenant, id));
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public PlanJob submit(String tenant, Long scenarioId, PlanningRequest request) {
        PlanScenario scenario = getOwned(tenant, scenarioId);
        return jobService.submitForScenario(tenant, request, scenario);
    }

    private PlanScenario getOwned(String tenant, Long id) {
        TenantScope.requireTenant(tenant);
        return repository.findByIdAndTenant(id, tenant).orElseThrow(() -> new PlanScenarioNotFoundException(id));
    }

    private String hash(PlanningRequest request) {
        try {
            PlanningMeta meta = request.meta();
            PlanningRequest hashInput = meta == null ? request : new PlanningRequest(
                    new PlanningMeta(null, meta.version(), meta.domainName(), meta.locale(), meta.timezone()),
                    request.domain(), request.horizon(), request.slots(), request.calendars(),
                    request.setupMatrices(), request.resources(), request.tasks(), request.constraints(),
                    request.objectives(), request.solverOptions(), request.initialSolution());
            byte[] canonicalJson = objectMapper.copy()
                    .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                    .writeValueAsBytes(hashInput);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonicalJson));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize the scenario base request", exception);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

}
