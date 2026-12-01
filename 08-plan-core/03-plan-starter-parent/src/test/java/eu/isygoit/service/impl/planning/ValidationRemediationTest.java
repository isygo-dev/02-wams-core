package eu.isygoit.service.impl.planning;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValidationRemediationTest {

    @Test
    void resolvesEnglishBundleAndSubstitutesArguments() {
        String remediation = ValidationRemediation.forIssue(
                "en", "LIMIT_EXCEEDED", "tasks", Map.of("limit", "tasks", "max", 25));

        assertEquals(
                "Reduce 'tasks' below the configured tasks limit of 25, or raise that server limit after reviewing capacity.",
                remediation);
    }

    @Test
    void resolvesFrenchAndArabicBundles() {
        assertTrue(ValidationRemediation.forIssue("fr-FR", "MISSING_REQUIRED_FIELD", "tasks", null)
                .startsWith("Renseignez la valeur obligatoire"));
        assertTrue(ValidationRemediation.forIssue("ar", "MISSING_REQUIRED_FIELD", "tasks", null)
                .startsWith("أدخل القيمة المطلوبة"));
    }

    @Test
    void unsupportedLocaleFallsBackToBaseBundle() {
        assertTrue(ValidationRemediation.forIssue("es", "MISSING_REQUIRED_FIELD", "tasks", null)
                .startsWith("Provide the required value"));
    }
}
