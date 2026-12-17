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
import java.util.Optional;

/**
 * Evaluates key policies (AWS-like JSON: Statement[{Effect, Principal, Action, Resource}]) and grants.
 * Statements carrying a Condition are not evaluated yet (US-KMS-046) and are ignored.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class KeyAuthorizationService implements IKeyAuthorizationService {

    private final KmsKeyPolicyRepository kmsKeyPolicyRepository;
    private final KmsKeyGrantRepository kmsKeyGrantRepository;
    private final ObjectMapper objectMapper;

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
        if (!StringUtils.hasText(principal)) {
            return Decision.deny("no authenticated principal");
        }
        List<String> names = principalNames(principal, tenant);

        Optional<KmsKeyPolicy> policy = kmsKeyPolicyRepository.findByTenantAndKeyId(tenant, keyId);
        boolean policyAllows = false;
        if (policy.isPresent() && StringUtils.hasText(policy.get().getPolicyDocument())) {
            JsonNode statements = statementsOf(policy.get().getPolicyDocument());
            boolean[] result = evaluateStatements(statements, names, action);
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
        if (hasActiveGrant(tenant, keyId, action, names)) {
            return Decision.allow("allowed by a grant");
        }
        if (tenantAdmin) {
            return Decision.allow("tenant administrator");
        }
        return Decision.deny("no policy statement or grant allows " + action.meaning());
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
    private boolean[] evaluateStatements(JsonNode statements, List<String> principals, IKmsActionType.Types action) {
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
            if (stmt.has("Condition")) {
                log.debug("Policy statement with a Condition is not evaluated (US-KMS-046)");
                continue;
            }
            if (!principalMatches(stmt.get("Principal"), principals) || !actionMatches(stmt.get("Action"), action)) {
                continue;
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

    private boolean hasActiveGrant(String tenant, String keyId, IKmsActionType.Types action, List<String> principals) {
        List<KmsKeyGrant> grants = kmsKeyGrantRepository
                .findByTenantAndKeyIdAndRevocationDateIsNullAndRetirementDateIsNull(tenant, keyId);
        if (grants == null) {
            return false;
        }
        for (KmsKeyGrant grant : grants) {
            if (!matchesName(String.valueOf(grant.getGranteePrincipal()), principals)) {
                continue;
            }
            if (grantOperations(grant).stream().anyMatch(op -> operationMatches(op, action))) {
                return true;
            }
        }
        return false;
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
