package eu.isygoit.benchmark;

import eu.isygoit.dto.request.SolverOptions;
import eu.isygoit.dto.response.Metrics;
import eu.isygoit.dto.response.ModelStats;
import eu.isygoit.dto.response.SearchStats;
import eu.isygoit.dto.response.SolveResult;
import eu.isygoit.enums.IEnumSolverStatus;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BenchmarkRunnerTest {

    @Test
    void csvRowsMatchTheCurrentHeaderWhenResultMetricsAreUnavailable() {
        String row = BenchmarkRunner.csvRow("input.json", "config", SolverOptions.ENGINE_CP_SAT,
                SolverOptions.SolverProfile.BALANCED, 1, null, "UNKNOWN", Map.of());

        assertEquals(BenchmarkRunner.COLUMNS.size(), row.split(",", -1).length);
    }

    @Test
    void csvRowsExposeCandidateAndNoIncumbentSearchMetrics() {
        ModelStats model = new ModelStats(12, 5, 7, 3, 4, 8, 2, 1, 0, 0, 0);
        SearchStats search = new SearchStats(11, 6, 0, null, null, null, 0);
        Metrics metrics = new Metrics(100, 10, 90, null, 1, model, search, List.of(),
                Map.of("presolved_vars", 2L, "presolved_constraints", 1L), 3L, 50L, 4L);
        SolveResult result = new SolveResult(IEnumSolverStatus.Types.UNKNOWN, null, List.of(), null, metrics);

        String[] fields = BenchmarkRunner.csvRow("input.json", "config", SolverOptions.ENGINE_CP_SAT,
                SolverOptions.SolverProfile.BALANCED, 1, result, "UNKNOWN", Map.of()).split(",", -1);

        assertEquals(BenchmarkRunner.COLUMNS.size(), fields.length);
        assertEquals("7", fields[BenchmarkRunner.COLUMNS.indexOf("candidates")]);
        assertEquals("3", fields[BenchmarkRunner.COLUMNS.indexOf("bool_vars")]);
        assertEquals("4", fields[BenchmarkRunner.COLUMNS.indexOf("int_vars")]);
        assertEquals("0", fields[BenchmarkRunner.COLUMNS.indexOf("solutions_found")]);
        assertEquals("11", fields[BenchmarkRunner.COLUMNS.indexOf("branches")]);
        assertEquals("6", fields[BenchmarkRunner.COLUMNS.indexOf("conflicts")]);
        assertEquals("2", fields[BenchmarkRunner.COLUMNS.indexOf("presolved_vars")]);
    }
}
