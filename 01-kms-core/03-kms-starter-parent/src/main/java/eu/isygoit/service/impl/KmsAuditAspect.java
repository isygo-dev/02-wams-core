package eu.isygoit.service.impl;

import eu.isygoit.controller.KmsController;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.service.IAuditService;
import eu.isygoit.service.RequestContextService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Records the failed KMS operations in the audit trail.
 * <p>
 * The controller already records the successful operations; its methods catch every exception and return an error
 * response, so the failures are detected here from the returned status (or from an exception escaping the method).
 * The audit row carries the exception class name (never the exception message) as error code. Auditing never
 * interferes with the request: any problem while writing the audit row is only logged.
 */
@Slf4j
@Aspect
@Component
@org.springframework.core.annotation.Order(org.springframework.core.Ordered.LOWEST_PRECEDENCE - 100)
@RequiredArgsConstructor
public class KmsAuditAspect {

    /**
     * Request attribute holding the encryption context of the call (read by the audit service).
     */
    public static final String ENCRYPTION_CONTEXT_ATTRIBUTE = "kms.audit.encryptionContext";
    private static final String STATUS_FAILURE = "FAILURE";
    /**
     * Controller methods whose name does not map directly to an action name.
     */
    private static final Map<String, String> ACTION_OVERRIDES = Map.of(
            "rotateKey", "ROTATE_KEY_ON_DEMAND",
            "listRetirableGrants", "LIST_RETIRED_GRANTS",
            "listCustomKeyStores", "LIST_CUSTOM_KEY_STORE"
    );
    private static final String[] KEY_ID_GETTERS = {"getKeyId", "getSourceKeyId", "getTargetKeyId", "getDestinationKeyId"};
    private final Map<String, Optional<IKmsActionType.Types>> actionCache = new ConcurrentHashMap<>();
    private final IAuditService auditService;
    private final RequestContextService requestContextService;
    private final eu.isygoit.repository.KmsKeyRepository kmsKeyRepository;

    /**
     * Audits the failed calls of the KMS controller.
     *
     * @param joinPoint the intercepted controller call
     * @return the controller result, unchanged
     * @throws Throwable the exception thrown by the controller, unchanged
     */
    @Around("execution(public org.springframework.http.ResponseEntity eu.isygoit.controller.KmsController.*(..))")
    public Object auditFailures(ProceedingJoinPoint joinPoint) throws Throwable {
        putMdc(joinPoint);
        try {
            return doAudit(joinPoint);
        } finally {
            org.slf4j.MDC.remove("tenant");
            org.slf4j.MDC.remove("keyId");
            org.slf4j.MDC.remove("kmsAction");
        }
    }

    /**
     * Puts the tenant, key and operation of the call in the logging context: every log line of the request carries
     * them (see logging.pattern.level).
     */
    private void putMdc(ProceedingJoinPoint joinPoint) {
        try {
            org.slf4j.MDC.put("kmsAction", joinPoint.getSignature().getName());
            String keyId = extractKeyId(joinPoint);
            if (keyId != null) {
                org.slf4j.MDC.put("keyId", keyId);
            }
            String tenant = requestContextService.getCurrentContext().getSenderTenant();
            if (tenant != null) {
                org.slf4j.MDC.put("tenant", tenant);
            }
        } catch (Exception ignored) {
            // diagnostics only
        }
    }

    private Object doAudit(ProceedingJoinPoint joinPoint) throws Throwable {
        long start = System.currentTimeMillis();
        exposeEncryptionContext(joinPoint);
        Object result;
        try {
            result = joinPoint.proceed();
        } catch (Throwable t) {
            record(joinPoint, t.getClass().getSimpleName(), start);
            throw t;
        }
        if (result instanceof ResponseEntity<?> response && response.getStatusCode().isError()) {
            record(joinPoint, errorCode(response), start);
        }
        return result;
    }

    private void record(ProceedingJoinPoint joinPoint, String errorCode, long start) {
        String methodName = joinPoint.getSignature().getName();
        try {
            Optional<IKmsActionType.Types> action = actionCache.computeIfAbsent(methodName, this::toAction);
            if (action.isEmpty()) {
                return;
            }
            var context = requestContextService.getCurrentContext();
            String keyId = extractKeyId(joinPoint);
            errorCode = unavailableKeyCode(context.getSenderTenant(), keyId, errorCode);
            auditService.logAction(
                    context.getSenderTenant(),
                    action.get(),
                    keyId,
                    context.getSenderUser(),
                    context.getIpOrigin(),
                    KmsAuthorizationAspect.ACCESS_DENIED_CODE.equals(errorCode) ? "DENIED" : STATUS_FAILURE,
                    errorCode,
                    System.currentTimeMillis() - start
            );
        } catch (Exception e) {
            log.warn("Failed to audit the failed operation {}: {}", methodName, e.getMessage());
        }
    }

    /**
     * A failed use of a key that is pending deletion is reported as KeyUnavailable and logged as a warning so that
     * operators can alarm on it (US-KMS-041).
     */
    private String unavailableKeyCode(String tenant, String keyId, String errorCode) {
        if (keyId == null || !(errorCode.contains("DisabledKey") || errorCode.contains("InvalidKeyState")
                || errorCode.contains("KeyUnavailable"))) {
            return errorCode;
        }
        try {
            boolean pending = kmsKeyRepository.findByTenantAndKeyId(tenant, keyId)
                    .map(k -> eu.isygoit.enums.IEnumKeyStatus.Types.PENDING_DELETION.equals(k.getKeyStatus()))
                    .orElse(false);
            if (pending) {
                log.warn("USE_OF_PENDING_DELETION_KEY: key {} (tenant {}) is pending deletion and was used", keyId, tenant);
                return "KeyUnavailable";
            }
        } catch (Exception e) {
            log.debug("Pending deletion check skipped: {}", e.getMessage());
        }
        return errorCode;
    }

    /**
     * Makes the encryption context of the request body available to the audit row of this request.
     */
    private void exposeEncryptionContext(ProceedingJoinPoint joinPoint) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return;
        }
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
                            attributes.setAttribute(ENCRYPTION_CONTEXT_ATTRIBUTE, value, RequestAttributes.SCOPE_REQUEST);
                            return;
                        }
                    }
                } catch (ReflectiveOperationException ignored) {
                    // this request type has no encryption context
                }
            }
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

    private String errorCode(ResponseEntity<?> response) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            Object code = attributes.getAttribute(KmsController.AUDIT_ERROR_CODE_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
            if (code != null) {
                return code.toString();
            }
        }
        return "HTTP_" + response.getStatusCode().value();
    }

    /**
     * Key id (or alias name) of the call: the "keyId"/"aliasName" path variable, otherwise the key id of the request body.
     */
    private String extractKeyId(ProceedingJoinPoint joinPoint) {
        Object[] args = joinPoint.getArgs();
        if (joinPoint.getSignature() instanceof MethodSignature signature && signature.getParameterNames() != null) {
            String[] names = signature.getParameterNames();
            for (int i = 0; i < args.length && i < names.length; i++) {
                if (args[i] instanceof String value && ("keyId".equals(names[i]) || "aliasName".equals(names[i]))) {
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
