package eu.isygoit.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.isygoit.dto.data.PlanScenarioCreateRequest;
import eu.isygoit.dto.data.PlanScenarioDto;
import eu.isygoit.dto.request.PlanningMeta;
import eu.isygoit.dto.request.PlanningRequest;
import eu.isygoit.dto.request.Task;
import eu.isygoit.model.PlanScenario;
import eu.isygoit.repository.PlanScenarioRepository;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlanScenarioServiceTest {

    private static PlanningRequest request(String clientRef, Map<String, Object> attributes) {
        Task task = new Task("task-1", null, null, 1, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, attributes);
        return new PlanningRequest(new PlanningMeta(clientRef, "2.0", "test", "en", "UTC"),
                null, null, null, null, null, null, java.util.List.of(task), null, null, null, null);
    }

    private static Map<String, Object> attributes(String firstKey, String secondKey) {
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put(firstKey, "value");
        attributes.put(secondKey, "value");
        return attributes;
    }

    @Test
    void baseRequestHashDoesNotDependOnMapInsertionOrder() {
        PlanScenarioRepository repository = mock(PlanScenarioRepository.class);
        when(repository.save(any(PlanScenario.class))).thenAnswer(invocation -> invocation.getArgument(0));
        PlanScenarioService service = new PlanScenarioService(repository, mock(PlanJobService.class),
                new ObjectMapper().findAndRegisterModules());

        PlanScenarioDto first = service.create("tenant-a",
                new PlanScenarioCreateRequest("Scenario", null, request("ref-a", attributes("alpha", "beta"))));
        PlanScenarioDto second = service.create("tenant-a",
                new PlanScenarioCreateRequest("Scenario", null, request("ref-b", attributes("beta", "alpha"))));

        assertEquals(first.baseRequestHash(), second.baseRequestHash());
    }
}
