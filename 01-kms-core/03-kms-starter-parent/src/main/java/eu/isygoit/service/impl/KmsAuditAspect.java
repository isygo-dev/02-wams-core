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

    /**
     * Audits the failed calls of the KMS controller.
     *
     * @param joinPoint the intercepted controller call
     * @return the controller result, unchanged
     * @throws Throwable the exception thrown by the controller, unchanged
     */
    @Around("execution(public org.springframework.http.ResponseEntity eu.isygoit.controller.KmsController.*(..))")
    public Object auditFailures(ProceedingJoinPoint joinPoint) throws Throwable {
        long start = System.currentTimeMillis();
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
            auditService.logAction(
                    context.getSenderTenant(),
                    action.get(),
                    extractKeyId(joinPoint),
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
