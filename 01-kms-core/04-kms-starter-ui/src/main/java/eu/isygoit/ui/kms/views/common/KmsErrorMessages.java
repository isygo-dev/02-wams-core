package eu.isygoit.ui.kms.views.common;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.isygoit.i18n.I18n;
import feign.FeignException;

/**
 * Turns the error of a KMS call into a message that helps the user (and the developer) to fix the problem: when the
 * server answers with the structured error body {code, message, hint, requestId}, those parts are shown; otherwise the
 * raw body (400/500) or the exception message is used, as before.
 */
public final class KmsErrorMessages {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private KmsErrorMessages() {
    }

    public static String of(FeignException ex) {
        return of(ex, false);
    }

    /**
     * @param rawBodyForAnyStatus when true the raw body is returned for any status (not only 400/500) when the server
     *                            did not send the structured error body
     */
    public static String of(FeignException ex, boolean rawBodyForAnyStatus) {
        String body = null;
        try {
            body = ex.contentUTF8();
        } catch (Exception ignored) {
            // no body
        }
        if (body != null && body.trim().startsWith("{")) {
            try {
                JsonNode node = MAPPER.readTree(body);
                if (node.hasNonNull("code")) {
                    StringBuilder text = new StringBuilder("[").append(node.get("code").asText()).append("] ")
                            .append(node.path("message").asText(""));
                    if (node.hasNonNull("hint")) {
                        text.append("\n").append(I18n.tWithDefault("kms.error.hint", "Hint: ")).append(node.get("hint").asText());
                    }
                    if (node.hasNonNull("requestId")) {
                        text.append("\n").append(I18n.tWithDefault("kms.error.request.id", "Request id: ")).append(node.get("requestId").asText());
                    }
                    return text.toString();
                }
            } catch (Exception ignored) {
                // not the structured body: fall through
            }
        }
        if (ex.status() == 429) {
            return I18n.tWithDefault("kms.error.throttling", "Too many requests: wait a moment and retry.");
        }
        if (ex.status() == 403) {
            return I18n.tWithDefault("kms.error.access.denied",
                    "Access denied: you are not allowed to do this on this key (check its key policy and grants).");
        }
        if ((rawBodyForAnyStatus || ex.status() == 500 || ex.status() == 400) && body != null && !body.isBlank()) {
            return body;
        }
        return ex.getMessage();
    }
}
