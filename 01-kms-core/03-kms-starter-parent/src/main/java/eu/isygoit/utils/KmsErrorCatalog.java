package eu.isygoit.utils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The stable error codes of the KMS API with their meaning and how to fix them (US-KMS-044). Single source for the
 * error body hint and for GET /api/v1/private/kms/errors. The HTTP status is indicative: the one actually returned is
 * decided by the shared exception handler.
 */
public final class KmsErrorCatalog {

    private static final Map<String, Entry> ENTRIES = new LinkedHashMap<>();

    static {
        add("NotFound", 404, "The key, alias, grant or version does not exist for the caller tenant.",
                "Check the id/alias spelling and that you call with the tenant that owns it; list keys with GET /keys.");
        add("Disabled", 409, "The key or key version is disabled or expired.",
                "Enable it (enableKey / enableKeyVersion), or import new key material if it expired; describeKey shows the status.");
        add("KeyUnavailable", 409, "The key is pending deletion (or import).",
                "Cancel the deletion (cancelKeyDeletion) or finish the import; using a key pending deletion is audited.");
        add("InvalidKeyUsage", 400, "The key usage or spec does not allow this operation.",
                "Use a key whose usage matches (ENCRYPT_DECRYPT, SIGN_VERIFY, GENERATE_VERIFY_MAC); describeKey lists the usable algorithms.");
        add("InvalidCiphertext", 400, "The ciphertext is malformed, tampered with, or the encryption context differs.",
                "Send the exact ciphertextBlob returned by encrypt and the same encryptionContext used to encrypt it.");
        add("IncorrectKey", 400, "The ciphertext was produced by another key.",
                "Decrypt with the key that encrypted it, or omit keyId when the ciphertext carries it (v2 envelope).");
        add("InvalidGrantId", 404, "The grant does not exist, or is already revoked or retired.",
                "List the grants of the key (listGrants) and use a current grantId.");
        add("InvalidState", 409, "The operation is not allowed in the current lifecycle state.",
                "Read the message: it names the state; describeKey shows the key status and pending deletion date.");
        add("AlreadyExists", 409, "The alias, tag or resource already exists.",
                "Use another name, or update the existing resource instead of creating it.");
        add("LimitExceeded", 409, "A quota or size limit is reached (keys, aliases, grants, tags, on-demand rotations).",
                "Remove unused resources or ask an administrator to raise the limit (app.kms.quota.* / app.kms.limits.*).");
        add("Throttling", 429, "The tenant exceeds its request rate.",
                "Retry after the Retry-After delay and spread the calls; use data keys instead of calling encrypt per record.");
        add("AccessDenied", 403, "The caller is not allowed to perform this operation on this key.",
                "Check the key policy and grants of the key; the audit row of the request (requestId) gives the reason.");
        add("ValidationError", 400, "A request field is missing or invalid.",
                "Read the message: it names the field; payload limits are 4096 bytes for encrypt/sign/MAC input.");
        add("InternalError", 500, "Unexpected server error.",
                "Report the requestId: the server log has the stack trace under that id.");
    }

    private KmsErrorCatalog() {
    }

    private static void add(String code, int status, String meaning, String hint) {
        ENTRIES.put(code, new Entry(code, status, meaning, hint));
    }

    public static Map<String, Entry> all() {
        return java.util.Collections.unmodifiableMap(ENTRIES);
    }

    /**
     * How to fix an error of this code, or null for a code that is not in the catalog.
     */
    public static String hintOf(String code) {
        Entry entry = ENTRIES.get(code);
        return entry == null ? null : entry.hint();
    }

    public record Entry(String code, int httpStatus, String meaning, String hint) {
    }
}
