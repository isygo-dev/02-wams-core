package eu.isygoit.utils;

import eu.isygoit.exception.ManagedException;

/**
 * Stable API error codes (US-KMS-044), derived from the exception that failed the call.
 */
public final class KmsErrorCodes {

    private KmsErrorCodes() {
    }

    public static String codeOf(Throwable e) {
        String n = e.getClass().getSimpleName();
        if (n.contains("KeyUnavailable")) return "KeyUnavailable";
        if (n.equals("GrantNotFoundException") || n.contains("InvalidGrant")) return "InvalidGrantId";
        if (n.contains("NotFound")) return "NotFound";
        if (n.contains("DisabledKey")) return "Disabled";
        if (n.contains("NotAllowedForUsage") || n.contains("InvalidKeyUsage")) return "InvalidKeyUsage";
        if (n.contains("InvalidCipherText") || n.contains("InvalidCiphertext")) return "InvalidCiphertext";
        if (n.contains("IncorrectKey")) return "IncorrectKey";
        if (n.contains("InvalidKeyState") || n.contains("KeyDeletion")) return "InvalidState";
        if (n.contains("AlreadyExists")) return "AlreadyExists";
        if (n.contains("LimitExceeded")) return "LimitExceeded";
        if (n.contains("Throttl")) return "Throttling";
        if (n.contains("AccessDenied")) return "AccessDenied";
        if (n.contains("Validation") || n.startsWith("Invalid") || n.startsWith("Missing") || n.startsWith("Null")) {
            return "ValidationError";
        }
        return e instanceof ManagedException ? n.replace("Exception", "") : "InternalError";
    }
}
