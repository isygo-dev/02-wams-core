package eu.isygoit.service.impl;

import eu.isygoit.dto.KmsDtos.AuditLogResponse;
import eu.isygoit.dto.KmsDtos.AuditLogResponse.LogEntry;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.model.KmsAuditLog;
import eu.isygoit.repository.KmsAuditLogRepository;
import eu.isygoit.service.IAuditService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
@Transactional
public class AuditServiceImpl implements IAuditService {

    @Autowired
    private KmsAuditLogRepository auditLogRepository;

    @Autowired(required = false)
    private KeyUsageCounterService usageCounters;

    @Override
    @Transactional(readOnly = true)
    public AuditLogResponse getAuditLogs(String tenant, String keyId,
                                         LocalDateTime fromDate, LocalDateTime toDate, Integer limit) {
        log.info("Getting audit logs for tenant: {} keyId: {} from: {} to: {}", tenant, keyId, fromDate, toDate);

        int pageSize = (limit != null && limit > 0) ? limit : 500;
        Pageable pageable = PageRequest.of(0, pageSize, Sort.by(Sort.Direction.DESC, "timestamp"));

        Page<KmsAuditLog> page;

        // Use explicit repository methods based on which date filters are present
        if (fromDate != null && toDate != null) {
            page = auditLogRepository.findByTenantAndKeyIdAndTimestampBetween(tenant, keyId, fromDate, toDate, pageable);
        } else if (fromDate != null) {
            page = auditLogRepository.findByTenantAndKeyIdAndTimestampGreaterThanEqual(tenant, keyId, fromDate, pageable);
        } else if (toDate != null) {
            page = auditLogRepository.findByTenantAndKeyIdAndTimestampLessThanEqual(tenant, keyId, toDate, pageable);
        } else {
            page = auditLogRepository.findByTenantAndKeyId(tenant, keyId, pageable);
        }

        List<LogEntry> entries = page.getContent().stream()
                .map(this::toEntry)
                .collect(Collectors.toList());

        return AuditLogResponse.builder()
                .logs(entries)
                .build();
    }

    @Override
    public void logAction(String tenant, IKmsActionType.Types action, String keyId, String principal, String ip) {
        logAction(tenant, action, keyId, principal, ip, "SUCCESS", null, null);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void logAction(String tenant, IKmsActionType.Types action, String keyId, String principal, String ip,
                          String status, String errorMessage, Long executionTimeMs) {
        log.info("Logging action: {} for tenant: {} keyId: {} principal: {} ip: {} status: {}",
                action, tenant, keyId, principal, ip, status);

        KmsAuditLog auditLog = KmsAuditLog.builder()
                .tenant(tenant)
                .keyId(keyId)
                .action(action)
                .principal(principal)
                .ipAddress(ip)
                .timestamp(LocalDateTime.now())
                .status(status)
                .errorMessage(errorMessage != null && errorMessage.length() > 1024 ? errorMessage.substring(0, 1024) : errorMessage)
                .executionTimeMs(executionTimeMs)
                .requestId(org.slf4j.MDC.get(eu.isygoit.filter.RequestIdFilter.MDC_KEY))
                .callerType("SYSTEM".equals(principal) ? "SYSTEM" : (principal != null && principal.startsWith("svc:") ? "SERVICE" : "USER"))
                .requestDetails(encryptionContextDetails())
                .build();

        auditLogRepository.save(auditLog);
        if (usageCounters != null && "SUCCESS".equals(status)) {
            usageCounters.record(tenant, keyId, action);
        }
    }

    /**
     * Encryption context of the current request (set by {@link KmsAuditAspect}) as JSON, for the audit row. The keys and
     * values of an encryption context are not secret by definition (they are also AAD) but must not carry secrets.
     */
    private String encryptionContextDetails() {
        try {
            var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
            if (attributes == null) {
                return null;
            }
            Object context = attributes.getAttribute(KmsAuditAspect.ENCRYPTION_CONTEXT_ATTRIBUTE,
                    org.springframework.web.context.request.RequestAttributes.SCOPE_REQUEST);
            if (context == null) {
                return null;
            }
            String json = new com.fasterxml.jackson.databind.ObjectMapper()
                    .writeValueAsString(java.util.Map.of("encryptionContext", context));
            return json.length() <= 2000 ? json : null;
        } catch (Exception e) {
            return null;
        }
    }

    private LogEntry toEntry(KmsAuditLog log) {
        return LogEntry.builder()
                .timestamp(log.getTimestamp())
                .action(log.getAction())
                .keyId(log.getKeyId())
                .principal(log.getPrincipal())
                .ipAddress(log.getIpAddress())
                .status(log.getStatus())
                .errorMessage(log.getErrorMessage())
                .executionTimeMs(log.getExecutionTimeMs())
                .requestId(log.getRequestId())
                .callerType(log.getCallerType())
                .keyVersionId(log.getKeyVersionId())
                .encryptionContext(log.getRequestDetails())
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public eu.isygoit.dto.KmsDtos.AuditPageResponse searchAuditLogs(String tenant, String keyId, IKmsActionType.Types action,
                                                                    String principal, LocalDateTime fromDate,
                                                                    LocalDateTime toDate, int page, int size) {
        int safeSize = Math.max(1, Math.min(size, 1000));
        int safePage = Math.max(0, page);
        org.springframework.data.jpa.domain.Specification<KmsAuditLog> spec =
                (root, query, cb) -> cb.equal(root.get("tenant"), tenant);
        if (keyId != null && !keyId.isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("keyId"), keyId));
        }
        if (action != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("action"), action));
        }
        if (principal != null && !principal.isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("principal"), principal));
        }
        if (fromDate != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("timestamp"), fromDate));
        }
        if (toDate != null) {
            spec = spec.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("timestamp"), toDate));
        }
        Page<KmsAuditLog> result = auditLogRepository.findAll(spec,
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "timestamp")));
        return eu.isygoit.dto.KmsDtos.AuditPageResponse.builder()
                .logs(result.getContent().stream().map(this::toEntry).collect(Collectors.toList()))
                .page(safePage)
                .size(safeSize)
                .totalElements(result.getTotalElements())
                .totalPages(result.getTotalPages())
                .build();
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void logSystemEvent(String tenant, IKmsActionType.Types action, String keyId, String keyVersionId,
                               String status, String errorCode) {
        log.info("Logging system event: {} for tenant: {} keyId: {} version: {} status: {}",
                action, tenant, keyId, keyVersionId, status);
        auditLogRepository.save(KmsAuditLog.builder()
                .tenant(tenant)
                .keyId(keyId)
                .action(action)
                .principal("SYSTEM")
                .timestamp(LocalDateTime.now())
                .status(status)
                .errorMessage(errorCode != null && errorCode.length() > 1024 ? errorCode.substring(0, 1024) : errorCode)
                .callerType("SYSTEM")
                .keyVersionId(keyVersionId)
                .build());
    }
}