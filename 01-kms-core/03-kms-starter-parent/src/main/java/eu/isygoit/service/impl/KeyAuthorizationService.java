package eu.isygoit.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.model.KmsKeyGrant;
import eu.isygoit.model.KmsKeyPolicy;
import eu.isygoit.repository.KmsKeyGrantRepository;
import eu.isygoit.repository.KmsKeyPolicyRepository;
import eu.isygoit.service.IKeyAuthorizationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Evaluates key policies (AWS-like JSON: Statement[{Effect, Principal, Action, Resource}]) and grants.
 * Conditions (StringEquals, StringLike, ForAllValues:StringEquals on the encryption context and the caller tenant) and
 * grant constraints are evaluated (US-KMS-046); a statement with an unsupported condition is ignored.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class KeyAuthorizationService implements IKeyAuthorizationService {

    private final KmsKeyPolicyRepository kmsKeyPolicyRepository;
    private final KmsKeyGrantRepository kmsKeyGrantRepository;
    private final ObjectMapper objectMapper;
    private final eu.isygoit.repository.KmsKeyRepository kmsKeyRepository;

    private static final String SERVICE_ALIAS_PREFIX = "alias/wams/";
    private static final java.util.Set<IKmsActionType.Types> CRYPTO_ACTIONS = java.util.EnumSet.of(
            IKmsActionType.Types.ENCRYPT, IKmsActionType.Types.DECRYPT, IKmsActionType.Types.RE_ENCRYPT,
            IKmsActionType.Types.SIGN, IKmsActionType.Types.VERIFY, IKmsActionType.Types.GENERATE_MAC,
            IKmsActionType.Types.VERIFY_MAC, IKmsActionType.Types.GENERATE_DATA_KEY,
            IKmsActionType.Types.GENERATE_DATA_KEY_WITHOUT_PLAINTEXT, IKmsActionType.Types.GENERATE_DATA_KEY_PAIR,
            IKmsActionType.Types.GENERATE_DATA_KEY_PAIR_WITHOUT_PLAINTEXT);

    /** off | permissive (default: log and audit only) | enforce */
    @Value("${app.kms.authz.mode:permissive}")
    private String modeValue = "permissive";

    /** Keys without a key policy keep the legacy behavior (allowed) unless this is false. */
    @Value("${app.kms.authz.allow-keys-without-policy:true}")
    private boolean allowKeysWithoutPolicy = true;

    @Override
    public Mode mode() {
        try {
            return Mode.valueOf(modeValue.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            log.warn("Unknown app.kms.authz.mode '{}', using permissive", modeValue);
            return Mode.PERMISSIVE;
        }
    }

    @Override
    public Decision evaluate(String tenant, String keyId, IKmsActionType.Types action, String principal, boolean tenantAdmin) {
        return evaluate(tenant, keyId, action, principal, tenantAdmin, null);
    }

    @Override
    public Decision evaluate(String tenant, String keyId, IKmsActionType.Types action, String principal,
                             boolean tenantAdmin, Map<String, String> encryptionContext) {
        if (!StringUtils.hasText(principal)) {
            return Decision.deny("no authenticated principal");
        }
        List<String> names = principalNames(principal, tenant);

        // A service-managed key (alias/wams/<service>) is only usable by its owner service, svc:<service>
        if (CRYPTO_ACTIONS.contains(action)) {
            String owner = serviceKeyOwner(tenant, keyId);
            if (owner != null) {
                return names.stream().anyMatch(n -> n.equalsIgnoreCase("svc:" + owner))
                        ? Decision.allow("owner of the service-managed key")
                        : Decision.deny("service-managed key: only svc:" + owner + " may use it");
            }
        }

        Optional<KmsKeyPolicy> policy = kmsKeyPolicyRepository.findByTenantAndKeyId(tenant, keyId);
        boolean policyAllows = false;
        if (policy.isPresent() && StringUtils.hasText(policy.get().getPolicyDocument())) {
            JsonNode statements = statementsOf(policy.get().getPolicyDocument());
            boolean[] result = evaluateStatements(statements, names, action, encryptionContext, tenant, keyId);
            if (result[0]) {
                return Decision.deny("explicit deny in the key policy");
            }
            policyAllows = result[1];
        } else if (allowKeysWithoutPolicy) {
            return Decision.allow("key without policy (legacy behavior)");
        }
        if (policyAllows) {
            return Decision.allow("allowed by the key policy");
        }
        if (hasActiveGrant(tenant, keyId, action, names, encryptionContext)) {
            return Decision.allow("allowed by a grant");
        }
        if (tenantAdmin) {
            return Decision.allow("tenant administrator");
        }
        return Decision.deny("no policy statement or grant allows " + action.meaning());
    }

    /**
     * Service owning the key when it is a service-managed key (primary alias alias/wams/<service>), else null.
     */
    private String serviceKeyOwner(String tenant, String keyId) {
        return kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                .map(k -> k.getPrimaryKeyAlias())
                .filter(a -> a != null && a.startsWith(SERVICE_ALIAS_PREFIX))
                .map(a -> a.substring(SERVICE_ALIAS_PREFIX.length()))
                .orElse(null);
    }

    // -- policy ------------------------------------------------------------------------------

    private JsonNode statementsOf(String document) {
        try {
            JsonNode root = objectMapper.readTree(document);
            return root == null ? null : root.get("Statement");
        } catch (Exception e) {
            log.warn("Unreadable key policy ignored: {}", e.getMessage());
            return null;
        }
    }

    /**
     * @return [explicitDeny, allow]
     */
    private boolean[] evaluateStatements(JsonNode statements, List<String> principals, IKmsActionType.Types action,
                                          Map<String, String> encryptionContext, String callerTenant, String keyId) {
        boolean deny = false;
        boolean allow = false;
        if (statements == null) {
            return new boolean[]{false, false};
        }
        List<JsonNode> list = new ArrayList<>();
        if (statements.isObject()) {
            list.add(statements);
        } else if (statements.isArray()) {
            statements.forEach(list::add);
        }
        for (JsonNode stmt : list) {
            if (!principalMatches(stmt.get("Principal"), principals) || !actionMatches(stmt.get("Action"), action)) {
                continue;
            }
            if (stmt.has("Condition")) {
                Boolean holds = conditionHolds(stmt.get("Condition"), encryptionContext, callerTenant, keyId);
                if (holds == null) {
                    log.warn("Policy statement ignored: it uses a condition operator or key that is not supported");
                    continue;
                }
                if (!holds) {
                    continue;
                }
            }
            String effect = stmt.path("Effect").asText("");
            if ("Deny".equalsIgnoreCase(effect)) {
                deny = true;
            } else if ("Allow".equalsIgnoreCase(effect)) {
                allow = true;
            }
        }
        return new boolean[]{deny, allow};
    }

    /**
     * Evaluates a statement Condition (all operators and keys must hold). Supported: operators StringEquals, StringLike,
     * ForAllValues:StringEquals; keys kms:EncryptionContext:&lt;name&gt;, kms:EncryptionContextKeys, kms:CallerTenant (alias kms:CallerAccount), kms:KeyUsage.
     *
     * @return true/false, or null when the condition uses something not supported (the statement is then ignored)
     */
    private Boolean conditionHolds(JsonNode condition, Map<String, String> context, String callerTenant, String keyId) {
        if (condition == null || !condition.isObject()) {
            return null;
        }
        Map<String, String> ctx = context == null ? Map.of() : context;
        for (var ops = condition.fields(); ops.hasNext(); ) {
            var op = ops.next();
            String operator = op.getKey();
            if (!List.of("StringEquals", "StringLike", "ForAllValues:StringEquals").contains(operator)) {
                return null;
            }
            for (var keys = op.getValue().fields(); keys.hasNext(); ) {
                var entry = keys.next();
                String condKey = entry.getKey();
                List<String> expected = new ArrayList<>();
                if (entry.getValue().isArray()) {
                    entry.getValue().forEach(v -> expected.add(v.asText()));
                } else {
                    expected.add(entry.getValue().asText());
                }
                boolean like = "StringLike".equals(operator);
                if (condKey.regionMatches(true, 0, "kms:EncryptionContext:", 0, 22)) {
                    String actual = ctx.get(condKey.substring(22));
                    if (actual == null || expected.stream().noneMatch(e -> stringMatches(e, actual, like))) {
                        return false;
                    }
                } else if ("kms:EncryptionContextKeys".equalsIgnoreCase(condKey)) {
                    if (operator.startsWith("ForAllValues")) {
                        if (!ctx.keySet().stream().allMatch(k -> expected.stream().anyMatch(e -> stringMatches(e, k, false)))) {
                            return false;
                        }
                    } else if (ctx.keySet().stream().noneMatch(k -> expected.stream().anyMatch(e -> stringMatches(e, k, like)))) {
                        return false;
                    }
                } else if ("kms:KeyUsage".equalsIgnoreCase(condKey)) {
                    String usage = kmsKeyRepository.findByTenantAndKeyId(callerTenant, keyId)
                            .map(k -> k.getKeyUsage() == null ? null : k.getKeyUsage().name())
                            .orElse(null);
                    if (usage == null || expected.stream().noneMatch(e -> stringMatches(e, usage, like))) {
                        return false;
                    }
                } else if ("kms:CallerTenant".equalsIgnoreCase(condKey) || "kms:CallerAccount".equalsIgnoreCase(condKey)) {
                    if (callerTenant == null || expected.stream().noneMatch(e -> stringMatches(e, callerTenant, like))) {
                        return false;
                    }
                } else {
                    return null;
                }
            }
        }
        return true;
    }

    private boolean stringMatches(String expected, String actual, boolean wildcard) {
        if (!wildcard) {
            return expected.equals(actual);
        }
        String regex = java.util.regex.Pattern.quote(expected).replace("*", "\\E.*\\Q").replace("?", "\\E.\\Q");
        return actual.matches(regex);
    }

    private boolean principalMatches(JsonNode node, List<String> principals) {
        if (node == null) {
            return false;
        }
        if (node.isTextual()) {
            return matchesName(node.asText(), principals);
        }
        if (node.isArray()) {
            for (JsonNode n : node) {
                if (principalMatches(n, principals)) return true;
            }
            return false;
        }
        if (node.isObject()) {
            for (var it = node.fields(); it.hasNext(); ) {
                var entry = it.next();
                String key = entry.getKey();
                if ("wams".equalsIgnoreCase(key) || "aws".equalsIgnoreCase(key)) {
                    if (principalMatches(entry.getValue(), principals)) return true;
                }
            }
        }
        return false;
    }

    private boolean matchesName(String policyPrincipal, List<String> principals) {
        if ("*".equals(policyPrincipal)) {
            return true;
        }
        for (String p : principals) {
            if (p.equalsIgnoreCase(policyPrincipal)) return true;
        }
        return false;
    }

    private boolean actionMatches(JsonNode node, IKmsActionType.Types action) {
        if (node == null) {
            return false;
        }
        if (node.isArray()) {
            for (JsonNode n : node) {
                if (actionMatches(n, action)) return true;
            }
            return false;
        }
        String value = node.asText("");
        if ("*".equals(value) || "kms:*".equalsIgnoreCase(value)) {
            return true;
        }
        String wanted = "kms:" + action.meaning();
        if (value.endsWith("*")) {
            return wanted.toLowerCase(Locale.ROOT).startsWith(value.substring(0, value.length() - 1).toLowerCase(Locale.ROOT));
        }
        return wanted.equalsIgnoreCase(value);
    }

    // -- grants ------------------------------------------------------------------------------

    private boolean hasActiveGrant(String tenant, String keyId, IKmsActionType.Types action, List<String> principals,
                                   Map<String, String> encryptionContext) {
        List<KmsKeyGrant> grants = kmsKeyGrantRepository
                .findByTenantAndKeyIdAndRevocationDateIsNullAndRetirementDateIsNull(tenant, keyId);
        if (grants == null) {
            return false;
        }
        for (KmsKeyGrant grant : grants) {
            if (!matchesName(String.valueOf(grant.getGranteePrincipal()), principals)) {
                continue;
            }
            if (grantOperations(grant).stream().anyMatch(op -> operationMatches(op, action))
                    && constraintsHold(grant, encryptionContext)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Grant constraints: EncryptionContextSubset (every listed pair is in the request context) and
     * EncryptionContextEquals (same pairs). A grant without constraints has none to satisfy.
     */
    private boolean constraintsHold(KmsKeyGrant grant, Map<String, String> context) {
        if (!StringUtils.hasText(grant.getConstraints())) {
            return true;
        }
        try {
            JsonNode node = objectMapper.readTree(grant.getConstraints());
            if (node == null || !node.isObject()) {
                return true;
            }
            Map<String, String> ctx = context == null ? Map.of() : context;
            JsonNode subset = node.get("encryptionContextSubset");
            if (subset != null && subset.isObject()) {
                for (var it = subset.fields(); it.hasNext(); ) {
                    var e = it.next();
                    if (!e.getValue().asText().equals(ctx.get(e.getKey()))) {
                        return false;
                    }
                }
            }
            JsonNode equal = node.get("encryptionContextEquals");
            if (equal != null && equal.isObject()) {
                if (equal.size() != ctx.size()) {
                    return false;
                }
                for (var it = equal.fields(); it.hasNext(); ) {
                    var e = it.next();
                    if (!e.getValue().asText().equals(ctx.get(e.getKey()))) {
                        return false;
                    }
                }
            }
            return true;
        } catch (Exception e) {
            log.warn("Unreadable grant constraints, the grant is not applied: {}", e.getMessage());
            return false;
        }
    }

    private List<String> grantOperations(KmsKeyGrant grant) {
        List<String> ops = new ArrayList<>();
        String raw = grant.getOperations();
        if (!StringUtils.hasText(raw)) {
            return ops;
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node != null && node.isArray()) {
                node.forEach(n -> ops.add(n.asText()));
                return ops;
            }
        } catch (Exception ignored) {
            // legacy comma separated form below
        }
        for (String op : raw.split(",")) {
            ops.add(op.trim());
        }
        return ops;
    }

    private boolean operationMatches(String operation, IKmsActionType.Types action) {
        String op = operation == null ? "" : operation.trim();
        if (op.regionMatches(true, 0, "kms:", 0, 4)) {
            op = op.substring(4);
        }
        // AWS grant operations ReEncryptFrom / ReEncryptTo both cover the ReEncrypt call
        if (action == IKmsActionType.Types.RE_ENCRYPT
                && (op.equalsIgnoreCase("ReEncryptFrom") || op.equalsIgnoreCase("ReEncryptTo"))) {
            return true;
        }
        return "*".equals(op) || op.equalsIgnoreCase(action.meaning()) || op.equalsIgnoreCase(action.name());
    }

    // -- principals --------------------------------------------------------------------------

    /**
     * The caller as "user", "user@tenant" and "svc:" forms are all accepted in policies and grants.
     */
    private List<String> principalNames(String principal, String tenant) {
        List<String> names = new ArrayList<>();
        names.add(principal);
        if (!principal.contains("@") && StringUtils.hasText(tenant)) {
            names.add(principal + "@" + tenant);
        }
        return names;
    }
}
