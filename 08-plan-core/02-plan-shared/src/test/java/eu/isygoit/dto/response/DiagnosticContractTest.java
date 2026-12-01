package eu.isygoit.dto.response;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DiagnosticContractTest {

    @Test
    void legacyConstructorsDefaultNewDiagnosticFields() {
        DiagnosticIssue issue = new DiagnosticIssue("CODE", "WARNING", "tasks[0]", "detail");
        CoreItem item = new CoreItem("TASK", "task-1", "REASON", "detail");
        UnassignedTask task = new UnassignedTask("task-2", "NOT_SELECTED", "reason", "suggestion", 4L);

        assertEquals(List.of(), issue.args());
        assertEquals(List.of(), issue.related());
        assertEquals(List.of(), item.args());
        assertEquals(List.of(), item.related());
        assertEquals(List.of(), task.related());
    }

    @Test
    void diagnosticCollectionsAreDefensivelyCopied() {
        List<String> args = new ArrayList<>(List.of("task-1"));
        List<EntityRef> related = new ArrayList<>(List.of(new EntityRef("TASK", "task-1")));
        DiagnosticIssue issue = new DiagnosticIssue(
                "CODE", "ERROR", "tasks[0]", "detail", "plan.error.code", args, "plan.hint.code", related);
        args.clear();
        related.clear();

        assertEquals(List.of("task-1"), issue.args());
        assertEquals(List.of(new EntityRef("TASK", "task-1")), issue.related());
    }
}
