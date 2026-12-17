package eu.isygoit.quartz.service;

import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.model.KmsKey;
import eu.isygoit.model.Tenant;
import eu.isygoit.repository.KmsKeyRepository;
import eu.isygoit.repository.TenantRepository;
import eu.isygoit.service.IAuditService;
import eu.isygoit.service.IKeyManagementService;
import lombok.extern.slf4j.Slf4j;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Service responsible for automatic key rotation based on configured rotation policies.
 * This job is scheduled to run every 4 hours via Quartz.
 */
@Slf4j
@Service
public class KeyRotationService extends AbstractJobService {

    @Autowired
    private KmsKeyRepository kmsKeyRepository;

    @Autowired
    private IKeyManagementService keyManagementService;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private IAuditService auditService;

    @org.springframework.beans.factory.annotation.Value("${app.kms.rotation.min-period-days:90}")
    private int rotationMinPeriodDays = 90;

    @org.springframework.beans.factory.annotation.Value("${app.kms.rotation.allow-asymmetric:false}")
    private boolean rotationAllowAsymmetric = false;

    @Override
    public void performJob(JobExecutionContext jobExecutionContext) {
        log.info("Starting automatic key rotation check...");

        // Fetch all tenants from the database
        List<Tenant> tenants = tenantRepository.findAll();
        if (CollectionUtils.isEmpty(tenants)) {
            log.warn("No tenants found, skipping key rotation check");
            return;
        }

        List<String> tenantNames = tenants.stream()
                .map(Tenant::getName) // assuming Tenant has a getName() method
                .collect(Collectors.toList());

        int totalRotated = 0;
        int totalSkippedReplicas = 0;
        int totalErrors = 0;

        for (String tenantName : tenantNames) {
            try {
                RotationResult result = rotateKeysForTenant(tenantName);
                totalRotated += result.rotatedCount;
                totalSkippedReplicas += result.skippedReplicaCount;
                totalErrors += result.errorCount;
            } catch (Exception e) {
                log.error("Error processing tenant: {}", tenantName, e);
                totalErrors++;
            }
        }

        log.info("Automatic key rotation completed. Total rotated: {}, Skipped replicas: {}, Errors: {}",
                totalRotated, totalSkippedReplicas, totalErrors);
    }

    private RotationResult rotateKeysForTenant(String tenant) {
        // Fetch all enabled keys with rotation enabled for this tenant
        List<KmsKey> keys = kmsKeyRepository.findByTenantAndKeyStatusAndRotationEnabled(
                tenant, IEnumKeyStatus.Types.ENABLED, true);

        if (CollectionUtils.isEmpty(keys)) {
            log.debug("No rotation-enabled keys found for tenant: {}", tenant);
            return new RotationResult(0, 0, 0);
        }

        LocalDateTime now = LocalDateTime.now();
        int rotatedCount = 0;
        int skippedReplicaCount = 0;
        int errorCount = 0;

        for (KmsKey key : keys) {
            // Each key is processed in isolation: one misconfigured key must not stop the others of the tenant
            try {
                // Skip replica keys – only primary keys should be rotated
                if (key.isReplicaKey()) {
                    log.debug("Skipping replica key: {} (tenant: {})", key.getKeyId(), tenant);
                    skippedReplicaCount++;
                    continue;
                }

                if (key.getRotationPeriodInDays() == null) {
                    log.error("Key {} (tenant: {}) has rotation enabled but no rotation period, skipping",
                            key.getKeyId(), tenant);
                    errorCount++;
                    continue;
                }

                // Determine base date for rotation: the first rotation is one period after rotation was enabled
                // (never immediately), the following ones one period after the last rotation
                LocalDateTime baseDate = key.getLastRotationDate();
                if (key.getRotationEnabledDate() != null
                        && (baseDate == null || key.getRotationEnabledDate().isAfter(baseDate))) {
                    baseDate = key.getRotationEnabledDate();
                }
                if (baseDate == null) {
                    baseDate = key.getCreateDate();
                }

                if (baseDate == null) {
                    log.error("Key {} (tenant: {}) has no creation date or last rotation date, skipping",
                            key.getKeyId(), tenant);
                    errorCount++;
                    continue;
                }

                // Calculate next rotation due date
                LocalDateTime dueDate = baseDate.plusDays(key.getRotationPeriodInDays());
                if (dueDate.isBefore(now) || dueDate.isEqual(now)) {
                    if ((!rotationAllowAsymmetric && !eu.isygoit.enums.IEnumKeySpec.Types.SYMMETRIC_DEFAULT.equals(key.getKeySpec()))
                            || key.getRotationPeriodInDays() < rotationMinPeriodDays) {
                        log.warn("Key {} (tenant: {}) rotates outside the current rotation rules (spec {}, period {} days): grandfathered",
                                key.getKeyId(), tenant, key.getKeySpec(), key.getRotationPeriodInDays());
                    }
                    log.info("Rotating key: {} (tenant: {}, last rotation: {}, period: {} days)",
                            key.getKeyId(), tenant, key.getLastRotationDate(), key.getRotationPeriodInDays());
                    var rotation = keyManagementService.rotateKeyAutomatic(tenant, key.getKeyId());
                    rotatedCount++;
                    audit(tenant, key.getKeyId(), rotation != null ? rotation.getNewVersionId() : null, "SUCCESS", null);
                }
            } catch (Exception e) {
                log.error("Failed to rotate key: {} (tenant: {})", key.getKeyId(), tenant, e);
                errorCount++;
                audit(tenant, key.getKeyId(), null, "FAILURE", e.getClass().getSimpleName());
            }
        }

        if (rotatedCount > 0 || skippedReplicaCount > 0 || errorCount > 0) {
            log.info("Tenant {}: rotated={}, skippedReplicas={}, errors={}",
                    tenant, rotatedCount, skippedReplicaCount, errorCount);
        }
        return new RotationResult(rotatedCount, skippedReplicaCount, errorCount);
    }

    /**
     * Records the automatic rotation in the audit trail; an audit problem never stops the job.
     */
    private void audit(String tenant, String keyId, String keyVersionId, String status, String errorCode) {
        try {
            auditService.logSystemEvent(tenant, IKmsActionType.Types.ROTATE_KEY_AUTOMATIC, keyId, keyVersionId, status, errorCode);
        } catch (Exception e) {
            log.warn("Failed to audit the rotation of key {} (tenant: {}): {}", keyId, tenant, e.getMessage());
        }
    }

    // Helper class to hold rotation results
    private static class RotationResult {
        final int rotatedCount;
        final int skippedReplicaCount;
        final int errorCount;

        RotationResult(int rotatedCount, int skippedReplicaCount, int errorCount) {
            this.rotatedCount = rotatedCount;
            this.skippedReplicaCount = skippedReplicaCount;
            this.errorCount = errorCount;
        }
    }
}