package eu.isygoit.service.impl.planning;

import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;

/**
 * Generic corrective guidance for request validation issues. Domain-specific remedies belong to clients.
 */
public final class ValidationRemediation {

    private ValidationRemediation() {
    }

    public static String forIssue(String language, String code, String path, Map<String, Object> args) {
        Locale locale = language == null || language.isBlank() ? Locale.ENGLISH : Locale.forLanguageTag(language);
        ResourceBundle bundle = ResourceBundle.getBundle(
                "i18n.plan.validation-remediation",
                locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_DEFAULT));
        String field = path == null || path.isBlank()
                ? bundle.getString("field.request")
                : bundle.getString("field.path").replace("{path}", path);
        Map<String, Object> values = args == null ? Map.of() : args;
        String result = bundle.getString(keyFor(code)).replace("{field}", field);
        for (Map.Entry<String, Object> argument : values.entrySet()) {
            result = result.replace("{" + argument.getKey() + "}", String.valueOf(argument.getValue()));
        }
        return result;
    }

    private static String keyFor(String code) {
        return switch (code == null ? "" : code) {
            case "MISSING_REQUIRED_FIELD" -> "required";
            case "LIMIT_EXCEEDED" -> "limit";
            case "UNKNOWN_REFERENCE" -> "unknown-reference";
            case "DUPLICATE_ID" -> "duplicate-id";
            case "TIME_NOT_ALIGNED" -> "time-not-aligned";
            case "TIME_OUT_OF_HORIZON" -> "time-out-of-horizon";
            case "INVALID_TIMEZONE" -> "invalid-timezone";
            case "INVALID_HORIZON", "HORIZON_TOO_LARGE" -> "invalid-horizon";
            case "CALENDAR_INVALID" -> "calendar-invalid";
            case "INVALID_DURATION", "DURATION_REQUIRED" -> "invalid-duration";
            case "INVALID_CAPACITY", "INVALID_DEMAND" -> "invalid-capacity";
            case "UNKNOWN_SOLVER" -> "unknown-solver";
            case "ENGINE_UNSUPPORTED_FEATURE", "ENGINE_UNSUPPORTED_CONSTRAINT",
                 "ENGINE_UNSUPPORTED_ENFORCEMENT", "ENGINE_UNSUPPORTED_OBJECTIVE" -> "unsupported-feature";
            case "PRECEDENCE_CYCLE" -> "precedence-cycle";
            case "INVALID_SCOPE" -> "invalid-scope";
            case "INVALID_REQUIREMENT" -> "invalid-requirement";
            case "INVALID_INITIAL_SOLUTION" -> "invalid-initial-solution";
            case "UNSUPPORTED_SCHEMA_VERSION" -> "unsupported-schema-version";
            default -> "generic";
        };
    }
}
