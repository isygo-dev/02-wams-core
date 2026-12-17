package eu.isygoit.utils;

import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.model.KmsKey;

/**
 * Error messages that tell the developer what is wrong and what to do (US-KMS-044).
 */
public final class KmsMessages {

    private KmsMessages() {
    }

    /**
     * Message for an operation refused because the key is not enabled.
     */
    public static String keyNotEnabled(KmsKey key) {
        if (key == null) {
            return "KMS Key is not enabled";
        }
        String fix;
        if (key.isExpired()) {
            fix = "its key material expired on " + key.getValidTo() + ": import new key material (importKeyMaterial) or use another key";
        } else if (IEnumKeyStatus.Types.PENDING_DELETION.equals(key.getKeyStatus())) {
            fix = "it is pending deletion since the schedule: cancel it with cancelKeyDeletion to use the key again";
        } else if (IEnumKeyStatus.Types.PENDING_IMPORT.equals(key.getKeyStatus())) {
            fix = "no key material was imported yet: call getParametersForImport then importKeyMaterial";
        } else {
            fix = "enable it with enableKey";
        }
        return "KMS Key is not enabled (keyId=" + key.getKeyId() + ", status=" + key.getKeyStatus() + "): " + fix;
    }
}
