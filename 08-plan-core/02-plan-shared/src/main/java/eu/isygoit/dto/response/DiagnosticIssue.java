package eu.isygoit.dto.response;

import java.util.List;

/**
 * A non-fatal observation of the solve pipeline (rounded calendars, clipped values, ignored hints...).
 *
 * @param code       stable code, for example CALENDAR_ROUNDED
 * @param severity   INFO | WARNING
 * @param path       location in the request, may be null
 * @param message    human readable detail
 * @param messageKey stable localization key
 * @param args       values for the message placeholders
 * @param hintKey    localization key for corrective guidance
 * @param related    request entities related to this issue
 */
public record DiagnosticIssue(
        String code,
        String severity,
        String path,
        String message,
        String messageKey,
        List<String> args,
        String hintKey,
        List<EntityRef> related) {

    public DiagnosticIssue(String code, String severity, String path, String message) {
        this(code, severity, path, message, null, List.of(), null, List.of());
    }

    public DiagnosticIssue {
        args = args == null ? List.of() : List.copyOf(args);
        related = related == null ? List.of() : List.copyOf(related);
    }
}
