package eu.isygoit.service;

import eu.isygoit.enums.IKmsActionType;

/**
 * Runtime authorization of the key operations (key policies, grants, tenant administrators).
 */
public interface IKeyAuthorizationService {

    Mode mode();

    /**
     * Decision order: explicit deny in the key policy, allow in the key policy, active grant covering the
     * operation, tenant administrator, otherwise deny. A key without policy follows
     * app.kms.authz.allow-keys-without-policy (default true: legacy behavior).
     *
     * @param tenant      the caller tenant
     * @param keyId       the resolved key id
     * @param action      the operation
     * @param principal   the caller (sender user)
     * @param tenantAdmin whether the caller is a tenant administrator
     */
    Decision evaluate(String tenant, String keyId, IKmsActionType.Types action, String principal, boolean tenantAdmin);

    /**
     * Same as above, also evaluating the policy conditions and the grant constraints on the encryption context of the
     * request (US-KMS-046). A null context means the operation carries none.
     */
    default Decision evaluate(String tenant, String keyId, IKmsActionType.Types action, String principal,
                              boolean tenantAdmin, java.util.Map<String, String> encryptionContext) {
        return evaluate(tenant, keyId, action, principal, tenantAdmin);
    }

    /**
     * Operating mode (app.kms.authz.mode).
     */
    enum Mode {
        /**
         * No authorization check.
         */
        OFF,
        /**
         * The decision is computed and logged/audited but never blocks the request.
         */
        PERMISSIVE,
        /**
         * A denied request is refused with HTTP 403.
         */
        ENFORCE
    }

    /**
     * Outcome of an authorization decision.
     */
    record Decision(boolean allowed, String reason) {
        public static Decision allow(String reason) {
            return new Decision(true, reason);
        }

        public static Decision deny(String reason) {
            return new Decision(false, reason);
        }
    }
}
