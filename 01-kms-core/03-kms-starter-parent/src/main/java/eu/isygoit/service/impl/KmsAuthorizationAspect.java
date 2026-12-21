package eu.isygoit.service.impl;

import eu.isygoit.controller.KmsController;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.service.IAuditService;
import eu.isygoit.service.IDataKeyService;
import eu.isygoit.service.IKeyAuthorizationService;
import eu.isygoit.service.RequestContextService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Authorizes the calls of the KMS controller against the key policy, the grants and the tenant administrator role
 * (US-KMS-006). It runs inside {@link KmsAuditAspect} so that a refusal is audited as a failed call.
 * <p>
 * Only calls that target one key are checked (tenant-level calls such as listing or creating keys are not).
 * The behavior depends on app.kms.authz.mode: OFF (nothing), PERMISSIVE (default: the decision is logged and
 * audited as WOULD_DENY, the request is not blocked) or ENFORCE (HTTP 403).
 */
@Slf4j
@Aspect
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 50)
@RequiredArgsConstructor
public class KmsAuthorizationAspect {

    /**
     * Request attribute read by {@link KmsAuditAspect} to name the failure.
     */
    public static final String ACCESS_DENIED_CODE = "AccessDenied";

    private static final Map<String, String> ACTION_OVERRIDES = Map.of(
            "rotateKey", "ROTATE_KEY_ON_DEMAND",
            "listRetirableGrants", "LIST_RETIRED_GRANTS",
            "listCustomKeyStores", "LIST_CUSTOM_KEY_STORE"
    );

    private static final String[] KEY_ID_GETTERS = {"getKeyId", "getSourceKeyId", "getTargetKeyId", "getDestinationKeyId"};

    private final Map<String, Optional<IKmsActionType.Types>> actionCache = new ConcurrentHashMap<>();

    private final IKeyAuthorizationService authorizationService;
    private final IDataKeyService dataKeyService;
    private final IAuditService auditService;
    private final RequestContextService requestContextService;
    private final eu.isygoit.repository.KmsAliasRepository kmsAliasRepository;

    @Around("execution(public org.springframework.http.ResponseEntity eu.isygoit.controller.KmsController.*(..))")
    public Object authorize(ProceedingJoinPoint joinPoint) throws Throwable {
        IKeyAuthorizationService.Mode mode = authorizationService.mode();
        if (mode == IKeyAuthorizationService.Mode.OFF) {
            return joinPoint.proceed();
        }
        String methodName = joinPoint.getSignature().getName();
        IKeyAuthorizationService.Decision decision = null;
        String keyId = null;
        String tenant = null;
        String principal = null;
        IKmsActionType.Types action = null;
        try {
            Optional<IKmsActionType.Types> mapped = actionCache.computeIfAbsent(methodName, this::toAction);
            var context = requestContextService.getCurrentContext();
            // Alias endpoints are checked against the key the alias points to; a decrypt without key id against the
            // key named in the v2 ciphertext envelope
            String keyOrAlias = extractAliasTarget(joinPoint, context.getSenderTenant());
            if (keyOrAlias == null) {
                keyOrAlias = extractKeyId(joinPoint);
            }
            if (keyOrAlias == null) {
                keyOrAlias = extractKeyIdFromEnvelope(joinPoint);
            }
            if (mapped.isPresent() && keyOrAlias != null) {
                action = mapped.get();
                tenant = context.getSenderTenant();
                principal = context.getSenderUser();
                keyId = dataKeyService.resolveKeyId(tenant, keyOrAlias);
                decision = authorizationService.evaluate(tenant, keyId, action, principal,
                        Boolean.TRUE.equals(context.getIsAdmin()), extractEncryptionContext(joinPoint));
            }
        } catch (Exception e) {
            // Unknown key/alias, no context...: the controller reports the real error itself
            log.debug("Authorization check skipped for {}: {}", methodName, e.getMessage());
        }

        if (decision == null || decision.allowed()) {
            return joinPoint.proceed();
        }

        log.warn("Authorization: {} on key {} by {} is not allowed ({}), mode {}", methodName, keyId, principal, decision.reason(), mode);
        if (mode == IKeyAuthorizationService.Mode.PERMISSIVE) {
            audit(tenant, action, keyId, principal, "WOULD_DENY", decision.reason());
            return joinPoint.proceed();
        }
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(KmsController.AUDIT_ERROR_CODE_ATTRIBUTE, ACCESS_DENIED_CODE, RequestAttributes.SCOPE_REQUEST);
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
    }

    private void audit(String tenant, IKmsActionType.Types action, String keyId, String principal, String status, String reason) {
        try {
            var context = requestContextService.getCurrentContext();
            auditService.logAction(tenant, action, keyId, principal, context.getIpOrigin(), status, reason, null);
        } catch (Exception e) {
            log.warn("Failed to audit the authorization decision: {}", e.getMessage());
        }
    }

    private Optional<IKmsActionType.Types> toAction(String methodName) {
        String name = ACTION_OVERRIDES.getOrDefault(methodName, methodName.replaceAll("([A-Z])", "_$1").toUpperCase());
        try {
            return Optional.of(IKmsActionType.Types.valueOf(name));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * Target key of the alias named by the "aliasName" path variable (null when there is none or it is unknown).
     */
    private String extractAliasTarget(ProceedingJoinPoint joinPoint, String tenant) {
        if (!(joinPoint.getSignature() instanceof MethodSignature signature) || signature.getParameterNames() == null) {
            return null;
        }
        String[] names = signature.getParameterNames();
        Object[] args = joinPoint.getArgs();
        for (int i = 0; i < args.length && i < names.length; i++) {
            if (args[i] instanceof String aliasName && "aliasName".equals(names[i])) {
                return kmsAliasRepository.findByTenantAndAliasName(tenant, aliasName)
                        .map(eu.isygoit.model.KmsAlias::getTargetKeyId)
                        .orElse(null);
            }
        }
        return null;
    }

    /**
     * Key id carried by the v2 envelope of the ciphertext of the request (decrypt without key id, US-KMS-043).
     */
    private String extractKeyIdFromEnvelope(ProceedingJoinPoint joinPoint) {
        for (Object arg : joinPoint.getArgs()) {
            if (arg == null || arg instanceof String || arg instanceof Number) {
                continue;
            }
            try {
                Method method = arg.getClass().getMethod("getCiphertextBlob");
                if (method.getReturnType() == String.class) {
                    Object blob = method.invoke(arg);
                    if (blob != null) {
                        var parsed = eu.isygoit.utils.CiphertextEnvelope.parseV2(
                                java.util.Base64.getDecoder().decode((String) blob));
                        if (parsed != null) {
                            return parsed.keyId();
                        }
                    }
                }
            } catch (ReflectiveOperationException | IllegalArgumentException ignored) {
                // no ciphertext in this request, or not Base64: the service reports it
            }
        }
        return null;
    }

    /**
     * Encryption context of the request body, when it has one.
     */
    @SuppressWarnings("unchecked")
    private Map<String, String> extractEncryptionContext(ProceedingJoinPoint joinPoint) {
        for (Object arg : joinPoint.getArgs()) {
            if (arg == null || arg instanceof String || arg instanceof Number) {
                continue;
            }
            for (String getter : new String[]{"getEncryptionContext", "getSourceEncryptionContext"}) {
                try {
                    Method method = arg.getClass().getMethod(getter);
                    if (Map.class.isAssignableFrom(method.getReturnType())) {
                        Object value = method.invoke(arg);
                        if (value != null) {
                            return (Map<String, String>) value;
                        }
                    }
                } catch (ReflectiveOperationException ignored) {
                    // this request type has no encryption context
                }
            }
        }
        return null;
    }

    private String extractKeyId(ProceedingJoinPoint joinPoint) {
        Object[] args = joinPoint.getArgs();
        if (joinPoint.getSignature() instanceof MethodSignature signature && signature.getParameterNames() != null) {
            String[] names = signature.getParameterNames();
            for (int i = 0; i < args.length && i < names.length; i++) {
                if (args[i] instanceof String value && "keyId".equals(names[i])) {
                    return value;
                }
            }
        }
        for (Object arg : args) {
            if (arg == null || arg instanceof String || arg instanceof Number) {
                continue;
            }
            for (String getter : KEY_ID_GETTERS) {
                try {
                    Method method = arg.getClass().getMethod(getter);
                    if (method.getReturnType() == String.class) {
                        Object value = method.invoke(arg);
                        if (value != null) {
                            return (String) value;
                        }
                    }
                } catch (ReflectiveOperationException ignored) {
                    // this request type has no such key id accessor
                }
            }
        }
        return null;
    }
}
