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
}
