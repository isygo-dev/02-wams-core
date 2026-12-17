package eu.isygoit.service;

import eu.isygoit.dto.KmsDtos.AuditLogResponse;
import eu.isygoit.enums.IKmsActionType;

import java.time.LocalDateTime;

/**
 * The interface Audit service.
 */
public interface IAuditService {

    /**
     * Get audit logs.
     *
     * @param tenant   the tenant
     * @param keyId    the key id
     * @param fromDate the from date
     * @param toDate   the to date
     * @param limit    the limit
     * @return the audit log response dto
     */
    AuditLogResponse getAuditLogs(String tenant, String keyId, LocalDateTime fromDate, LocalDateTime toDate, Integer limit);

    /**
     * Log action.
     *
     * @param tenant    the tenant
     * @param action    the action
     * @param keyId     the key id
     * @param principal the principal
     * @param ip        the ip
     */
    void logAction(String tenant, IKmsActionType.Types action, String keyId, String principal, String ip);

    /**
     * Records an action with its outcome in its own transaction, so that the record survives a rollback of the
     * business operation and a failure to write it never affects that operation.
     *
     * @param tenant          the tenant
     * @param action          the action
     * @param keyId           the key id (or alias name), may be null
     * @param principal       the principal
     * @param ip              the client ip
     * @param status          SUCCESS or FAILURE
     * @param errorMessage    error code (exception class or HTTP status), never a sensitive message
     * @param executionTimeMs the execution time in milliseconds, may be null
     */
    void logAction(String tenant, IKmsActionType.Types action, String keyId, String principal, String ip,
                   String status, String errorMessage, Long executionTimeMs);

    /**
     * Records a system event (scheduled job) with the key version it concerns; the caller type is SYSTEM.
     * The default implementation keeps the version out of the row.
     */
    default void logSystemEvent(String tenant, IKmsActionType.Types action, String keyId, String keyVersionId,
                                String status, String errorCode) {
        logAction(tenant, action, keyId, "SYSTEM", null, status, errorCode, null);
    }

    /**
     * Searches the audit rows of the tenant (US-KMS-051); every filter is optional. Newest first, paginated.
     */
    eu.isygoit.dto.KmsDtos.AuditPageResponse searchAuditLogs(String tenant, String keyId, IKmsActionType.Types action,
                                                              String principal, LocalDateTime fromDate,
                                                              LocalDateTime toDate, int page, int size);
}
