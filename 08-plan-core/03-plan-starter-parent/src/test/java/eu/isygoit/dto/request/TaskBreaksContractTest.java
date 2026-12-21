package eu.isygoit.dto.request;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Task breaks are an optional extension: requests that never mention them (school timetables, existing clients)
 * must read, copy and behave exactly as before.
 */
class TaskBreaksContractTest {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

    @Test
    void theOriginalTwentyArgumentConstructorStillWorksAndHasNoBreaks() {
        Task task = new Task("t1", null, null, 60, null, 1, 0, true, null, List.of(), null, null, null, List.of(),
                null, List.of(), null, Set.of(), List.of(), Map.of());

        assertTrue(task.breaks().isEmpty());
        assertEquals(0, task.totalBreakTicks());
    }

    @Test
    void jsonWithoutBreaksDeserializesToAnEmptyList() throws Exception {
        Task task = mapper.readValue("{\"id\":\"t1\",\"duration\":60}", Task.class);

        assertTrue(task.breaks().isEmpty());
    }

    @Test
    void jsonWithBreaksKeepsThemAndTotalsTheirLength() throws Exception {
        Task task = mapper.readValue("{\"id\":\"t1\",\"duration\":480,"
                        + "\"breaks\":[{\"offsetTicks\":120,\"lengthTicks\":30},{\"offsetTicks\":300,\"lengthTicks\":15}]}",
                Task.class);

        assertEquals(2, task.breaks().size());
        assertEquals(45, task.totalBreakTicks());
    }

    @Test
    void thePauseFreeConstructorAndTheBreakAwareOneProduceEqualTasksWhenBreaksAreEmpty() {
        Task legacy = new Task("t1", null, null, 60, null, 1, 0, true, null, List.of(), null, null, null,
                List.of(), null, List.of(), null, Set.of(), List.of(), Map.of());
        Task modern = new Task("t1", null, null, 60, null, 1, 0, true, null, List.of(), null, null, null,
                List.of(), null, List.of(), null, Set.of(), List.of(), Map.of(), List.of());

        assertEquals(legacy, modern);
    }
}
