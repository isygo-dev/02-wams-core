package eu.isygoit.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import eu.isygoit.dto.KmsDtos.*;
import eu.isygoit.exception.GrantConstraintException;
import eu.isygoit.exception.GrantNotFoundException;
import eu.isygoit.exception.KeyGrantException;
import eu.isygoit.exception.PolicySerializationException;
import eu.isygoit.model.KmsKeyGrant;
import eu.isygoit.model.KmsKeyPolicy;
import eu.isygoit.repository.KmsKeyGrantRepository;
import eu.isygoit.repository.KmsKeyPolicyRepository;
import eu.isygoit.repository.RepoHelper;
import eu.isygoit.service.IKeyPolicyService;
import eu.isygoit.utils.PaginationUtils;
import eu.isygoit.validator.KeyPolicyValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * The type Key policy service.
 */
@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class KeyPolicyService implements IKeyPolicyService {

    private final KeyPolicyValidator keyPolicyValidator;
    private final KmsKeyPolicyRepository kmsKeyPolicyRepository;
    private final KmsKeyGrantRepository kmsKeyGrantRepository;
    private final ObjectMapper objectMapper;

    /**
     * Maximum number of active grants per key (US-KMS-050); 0 or less = unlimited.
     */
    @org.springframework.beans.factory.annotation.Value("${app.kms.quota.max-grants-per-key:0}")
    private int maxGrantsPerKey = 0;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private TenantQuotaService tenantQuotaService;

    @Override
    public Map<String, Object> setKeyPolicy(String tenant, String keyId, PutKeyPolicyRequest request) {
        log.info("Setting key policy for tenant: {} keyId: {}", tenant, keyId);

        try {
            String policyJson = objectMapper.writeValueAsString(request.getPolicy());
            keyPolicyValidator.validatePolicyLockout(policyJson, request.getBypassPolicyLockoutSafetyCheck(), tenant);
            KmsKeyPolicy policy = kmsKeyPolicyRepository.findByTenantAndKeyId(tenant, keyId)
                    .orElse(KmsKeyPolicy.builder()
                            .tenant(tenant)
                            .keyId(keyId)
                            .build());

            policy.setPolicyDocument(policyJson);
            kmsKeyPolicyRepository.save(policy);

            return request.getPolicy();
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize policy", e);
            throw new PolicySerializationException("Failed to serialize policy", e);
        }
    }

    @Override
    public Map<String, Object> getKeyPolicy(String tenant, String keyId) {
        log.info("Getting key policy for tenant: {} keyId: {}", tenant, keyId);

        return kmsKeyPolicyRepository.findByTenantAndKeyId(tenant, keyId)
                .map(p -> {
                    try {
                        return objectMapper.readValue(p.getPolicyDocument(), new TypeReference<Map<String, Object>>() {
                        });
                    } catch (JsonProcessingException e) {
                        log.error("Failed to deserialize policy", e);
                        return new HashMap<String, Object>();
                    }
                })
                .orElseGet(() -> {
                    Map<String, Object> policy = new HashMap<>();
                    policy.put("Version", "2012-10-17");
                    policy.put("Statement", new Object[]{});
                    return policy;
                });
    }

    @Override
    public GrantResponse createGrant(String tenant, String keyId, CreateGrantRequest request) {
        log.info("Creating grant for tenant: {} keyId: {} principal: {}", tenant, keyId, request.getGranteePrincipal());

        int grantLimit = tenantQuotaService != null
                ? tenantQuotaService.limit(tenant, "max-grants-per-key", maxGrantsPerKey) : maxGrantsPerKey;
        if (grantLimit > 0
                && kmsKeyGrantRepository.countByTenantAndKeyIdAndRevocationDateIsNull(tenant, keyId) >= grantLimit) {
            throw new eu.isygoit.exception.KeyLimitExceededException("Grant quota reached for the key (" + grantLimit + ")");
        }

        validateGrant(request);

        String grantId = "grant-" + UUID.randomUUID();

        // Serialize operations to JSON
        String operationsJson = null;
        if (request.getOperations() != null && !request.getOperations().isEmpty()) {
            try {
                operationsJson = objectMapper.writeValueAsString(request.getOperations());
            } catch (Exception e) {
                throw new KeyGrantException("Failed to serialize operations to JSON", e);
            }
        }

        // Serialize constraints to JSON if present
        String constraintsJson = null;
        if (request.getConstraints() != null) {
            try {
                constraintsJson = objectMapper.writeValueAsString(request.getConstraints());
            } catch (Exception e) {
                throw new KeyGrantException("Failed to serialize constraints to JSON", e);
            }
        }

        KmsKeyGrant grant = KmsKeyGrant.builder()
                .tenant(tenant)
                .keyId(keyId)
                .grantId(grantId)
                .granteePrincipal(request.getGranteePrincipal())
                .retiringPrincipal(request.getRetiringPrincipal())
                .operations(operationsJson)
                .constraints(constraintsJson)
                .name(request.getName())
                .build();

        kmsKeyGrantRepository.save(grant);

        return GrantResponse.builder()
                .grantId(grantId)
                .keyId(keyId)
                .build();
    }

    @Override
    public String revokeGrant(String tenant, String keyId, String grantId) {
        log.info("Revoking grant: {} for tenant: {} keyId: {}", grantId, tenant, keyId);

        KmsKeyGrant grant = kmsKeyGrantRepository.findByTenantAndGrantId(tenant, grantId)
                .orElseThrow(() -> new GrantNotFoundException("Grant not found with id: " + grantId));

        // A grant can only be revoked through the key it belongs to
        if (grant.getKeyId() != null && !grant.getKeyId().equals(keyId)) {
            throw new GrantNotFoundException("Grant not found with id: " + grantId);
        }
        if (grant.getRevocationDate() != null || grant.getRetirementDate() != null) {
            throw new GrantNotFoundException("Grant already revoked or retired: " + grantId);
        }

        grant.setRevocationDate(LocalDateTime.now());
        kmsKeyGrantRepository.save(grant);

        return "REVOKED";
    }

    @Override
    public RetireGrantResponse retireGrant(String tenant, String grantId, RetireGrantRequest request) {
        log.info("Retiring grant: {} for tenant: {}", grantId, tenant);

        KmsKeyGrant grant = kmsKeyGrantRepository.findByTenantAndGrantId(tenant, grantId)
                .orElseThrow(() -> new GrantNotFoundException("Grant not found with id: " + grantId));

        if (grant.getRevocationDate() != null || grant.getRetirementDate() != null) {
            throw new GrantNotFoundException("Grant already revoked or retired: " + grantId);
        }

        grant.setRetirementDate(LocalDateTime.now());
        kmsKeyGrantRepository.save(grant);

        return new RetireGrantResponse(grant.getKeyId());
    }

    /**
     * A grant needs a grantee and only known operations ("*" or kms:*, with or without the kms: prefix); the
     * constraints must be consistent (a context cannot be both equal to and a subset of different values).
     */
    private void validateGrant(CreateGrantRequest request) {
        if (request.getGranteePrincipal() == null || request.getGranteePrincipal().isBlank()) {
            throw new KeyGrantException("A grant requires a grantee principal");
        }
        if (request.getOperations() != null) {
            for (String operation : request.getOperations()) {
                if (!isKnownOperation(operation)) {
                    throw new KeyGrantException("Unknown grant operation: " + operation);
                }
            }
        }
        var constraints = request.getConstraints();
        if (constraints != null && constraints.getEncryptionContextEquals() != null
                && constraints.getEncryptionContextSubset() != null) {
            throw new KeyGrantException("Use either EncryptionContextEquals or EncryptionContextSubset, not both");
        }
    }

    private boolean isKnownOperation(String operation) {
        if (operation == null || operation.isBlank()) {
            return false;
        }
        String op = operation.trim();
        if (op.regionMatches(true, 0, "kms:", 0, 4)) {
            op = op.substring(4);
        }
        if ("*".equals(op) || "ReEncryptFrom".equalsIgnoreCase(op) || "ReEncryptTo".equalsIgnoreCase(op)) {
            return true;
        }
        for (eu.isygoit.enums.IKmsActionType.Types type : eu.isygoit.enums.IKmsActionType.Types.values()) {
            if (type.meaning().equalsIgnoreCase(op) || type.name().equalsIgnoreCase(op)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public ListGrantsResponse listGrants(String tenant, String keyId, Integer limit, String nextToken) {
        log.info("Listing grants for tenant: {} keyId: {}", tenant, keyId);

        PaginationUtils.pageNumber(nextToken); // reject a malformed token with InvalidPaginationTokenException
        Pageable pageable = RepoHelper.resolvePageable(limit, nextToken, "createDate");
        Page<KmsKeyGrant> page = kmsKeyGrantRepository.findByTenantAndKeyId(tenant, keyId, pageable);

        return ListGrantsResponse.builder()
                .grants(page.getContent().stream()
                        .map(g -> {
                            try {
                                // Deserialize operations from JSON string to List<String>
                                List<String> operations = null;
                                if (g.getOperations() != null && !g.getOperations().isBlank()) {
                                    operations = objectMapper.readValue(g.getOperations(), new TypeReference<List<String>>() {
                                    });
                                }

                                // Deserialize constraints from JSON string to GrantConstraints
                                CreateGrantRequest.GrantConstraints constraints = null;
                                if (g.getConstraints() != null && !g.getConstraints().isBlank()) {
                                    constraints = objectMapper.readValue(g.getConstraints(), CreateGrantRequest.GrantConstraints.class);
                                }

                                return ListGrantsResponse.Grant.builder()
                                        .grantId(g.getGrantId())
                                        .granteePrincipal(g.getGranteePrincipal())
                                        .retiringPrincipal(g.getRetiringPrincipal())
                                        .operations(operations)
                                        .constraints(constraints)
                                        .name(g.getName())
                                        .createDate(g.getCreateDate())
                                        .status(g.getStatus() != null ? g.getStatus().name() : "ACTIVE")
                                        .build();
                            } catch (JsonProcessingException e) {
                                log.error("Failed to deserialize grant {}: {}", g.getGrantId(), e.getMessage());
                                throw new GrantConstraintException("Failed to deserialize grant", e);
                            }
                        })
                        .collect(Collectors.toList()))
                .nextToken(page.hasNext() ? String.valueOf(pageable.getPageNumber() + 1) : null)
                .numberOfElements(page.getNumberOfElements())
                .totalPages(page.getTotalPages())
                .totalElements(page.getTotalElements())
                .truncated(page.hasNext())
                .build();
    }

    @Override
    public ListRetirableGrantsResponse listRetirableGrants(String tenant, String retiringPrincipal, Integer limit, String nextToken) {
        log.info("Listing retirable grants for tenant: {} retiringPrincipal: {}", tenant, retiringPrincipal);

        PaginationUtils.pageNumber(nextToken); // reject a malformed token with InvalidPaginationTokenException
        Pageable pageable = RepoHelper.resolvePageable(limit, nextToken, "createDate");

        // Find active grants that the principal can retire
        Page<KmsKeyGrant> page = kmsKeyGrantRepository.findByTenantAndRetiringPrincipalAndRevocationDateIsNullAndRetirementDateIsNull(
                tenant, retiringPrincipal, pageable);

        List<ListGrantsResponse.Grant> grants = page.getContent().stream()
                .map(g -> eu.isygoit.dto.KmsDtos.ListGrantsResponse.Grant.builder()
                        .grantId(g.getGrantId())
                        .granteePrincipal(g.getGranteePrincipal())
                        .retiringPrincipal(retiringPrincipal)
                        .operations(Arrays.asList(g.getOperations().split(",")))
                        .constraints(null) // TODO: parse constraints if stored as JSON
                        .createDate(g.getCreateDate())
                        .keyId(g.getKeyId())
                        .name(g.getName())
                        .build())
                .collect(Collectors.toList());

        return ListRetirableGrantsResponse.builder()
                .grants(grants)
                .nextToken(page.hasNext() ? String.valueOf(pageable.getPageNumber() + 1) : null)
                .numberOfElements(page.getNumberOfElements())
                .totalPages(page.getTotalPages())
                .totalElements(page.getTotalElements())
                .truncated(page.hasNext())
                .build();
    }
}

