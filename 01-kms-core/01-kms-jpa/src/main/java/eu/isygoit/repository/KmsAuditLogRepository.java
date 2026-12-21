package eu.isygoit.repository;

import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.model.KmsAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface KmsAuditLogRepository extends JpaRepository<KmsAuditLog, Long>,
        org.springframework.data.jpa.repository.JpaSpecificationExecutor<KmsAuditLog> {

    // Basic filter: only keyId
    Page<KmsAuditLog> findByTenantAndKeyId(String tenant, String keyId, Pageable pageable);

    // Filter: keyId + timestamp between from and to (both inclusive)
    Page<KmsAuditLog> findByTenantAndKeyIdAndTimestampBetween(String tenant, String keyId,
                                                              LocalDateTime from, LocalDateTime to,
                                                              Pageable pageable);

    // Filter: keyId + timestamp >= fromDate
    Page<KmsAuditLog> findByTenantAndKeyIdAndTimestampGreaterThanEqual(String tenant, String keyId,
                                                                       LocalDateTime from, Pageable pageable);

    // Filter: keyId + timestamp <= toDate
    Page<KmsAuditLog> findByTenantAndKeyIdAndTimestampLessThanEqual(String tenant, String keyId,
                                                                    LocalDateTime to, Pageable pageable);

    // Optional: count by action (unused in service but kept)
    long countByTenantAndActionAndKeyId(String tenant, IKmsActionType.Types action, String keyId);

    /**
     * Ids of the audit rows older than the given date (one bounded batch, used by the retention purge).
     */
    @Query("select audit.id from KmsAuditLog audit where audit.timestamp < :before order by audit.id")
    List<Long> findIdsOlderThan(@Param("before") LocalDateTime before, Pageable pageable);

    // Latest log for a key
    Optional<KmsAuditLog> findFirstByTenantAndKeyIdOrderByTimestampDesc(String tenant, String keyId);

    @Query("select count(case when audit.action = :encryptAction then 1 end) as encryptCount, " +
            "count(case when audit.action = :decryptAction then 1 end) as decryptCount, " +
            "max(audit.timestamp) as lastUsedDate " +
            "from KmsAuditLog audit where audit.tenant = :tenant and audit.keyId = :keyId")
    UsageStatsProjection getUsageStatsByTenantAndKeyId(
            @Param("tenant") String tenant,
            @Param("keyId") String keyId,
            @Param("encryptAction") IKmsActionType.Types encryptAction,
            @Param("decryptAction") IKmsActionType.Types decryptAction);

    interface UsageStatsProjection {
        Long getEncryptCount();

        Long getDecryptCount();

        LocalDateTime getLastUsedDate();
    }
}