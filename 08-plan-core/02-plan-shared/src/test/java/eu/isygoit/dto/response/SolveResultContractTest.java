package eu.isygoit.dto.response;

import eu.isygoit.dto.request.PlanningMeta;
import eu.isygoit.enums.IEnumSolverStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SolveResultContractTest {

    @Test
    void legacyConstructorUsesCurrentSchemaVersion() {
        SolveResult result = new SolveResult(IEnumSolverStatus.Types.UNKNOWN, null, List.of(), null, null);

        assertThat(result.schemaVersion()).isEqualTo(PlanningMeta.SCHEMA_VERSION);
    }

    @Test
    void missingSchemaVersionDefaultsToCurrentVersion() {
        SolveResult result = new SolveResult(IEnumSolverStatus.Types.UNKNOWN, null, List.of(), null, null, null);

        assertThat(result.schemaVersion()).isEqualTo(PlanningMeta.SCHEMA_VERSION);
    }
}
