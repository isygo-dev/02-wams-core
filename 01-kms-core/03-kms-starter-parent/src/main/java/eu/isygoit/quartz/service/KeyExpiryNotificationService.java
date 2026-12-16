package eu.isygoit.quartz.service;

import eu.isygoit.enums.IEnumKeyExpirationModel;
import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.enums.IEnumKeyStatus;
import eu.isygoit.model.KmsKey;
import eu.isygoit.model.Tenant;
import eu.isygoit.repository.KmsKeyRepository;
import eu.isygoit.repository.TenantRepository;
import eu.isygoit.service.IAuditService;
import lombok.extern.slf4j.Slf4j;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Service responsible for sending notifications about keys that are about to expire.
 * This job is scheduled to run daily (e.g., at 09:00) via Quartz.
 */
@Slf4j
@Service
public class KeyExpiryNotificationService extends AbstractJobService {

    @Autowired
    private KmsKeyRepository kmsKeyRepository;

    @Autowired
    private TenantRepository tenantRepository;

    @Autowired
    private IAuditService auditService;

    @Value("${kms.key.expiry.warning.days:7}") // configurable warning period, default 7 days
    private int warningDays;

    @Override
    public void performJob(JobExecutionContext jobExecutionContext) {
        log.info("Starting key expiry notification check...");

        // Fetch all tenants
        List<Tenant> tenants = tenantRepository.findAll();
        if (CollectionUtils.isEmpty(tenants)) {
            log.warn("No tenants found, skipping expiry notification check");
            return;
        }

        List<String> tenantNames = tenants.stream()
                .map(Tenant::getName)
                .collect(Collectors.toList());

        int totalNotified = 0;
        int totalErrors = 0;

        for (String tenantName : tenantNames) {
            try {
                NotificationResult result = notifyExpiringKeysForTenant(tenantName);
                totalNotified += result.notifiedCount;
                totalErrors += result.errorCount;
            } catch (Exception e) {
                log.error("Error processing tenant: {}", tenantName, e);
                totalErrors++;
            }
        }

        log.info("Key expiry notification completed. Notifications sent: {}, Errors: {}", totalNotified, totalErrors);
    }

    private NotificationResult notifyExpiringKeysForTenant(String tenant) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime warningThreshold = now.plusDays(warningDays);

        // Find enabled keys whose expiration date is between now and now+warningDays
        List<KmsKey> expiringKeys = kmsKeyRepository.findByTenantAndExpirationModelAndValidToBetween(
                tenant,
                IEnumKeyExpirationModel.Types.KEY_MATERIAL_EXPIRES,
                now,
                warningThreshold
        );

        if (CollectionUtils.isEmpty(expiringKeys)) {
            log.debug("No expiring keys found for tenant: {}", tenant);
            return new NotificationResult(0, 0);
        }

        int notifiedCount = 0;
        int errorCount = 0;

        for (KmsKey key : expiringKeys) {
            try {
                // Only enabled keys are notified, and each expiration date only once
                if (!IEnumKeyStatus.Types.ENABLED.equals(key.getKeyStatus())
                        || key.getValidTo().equals(key.getExpiryNotifiedValidTo())) {
                    continue;
                }
                log.info("Key will expire soon: {} (tenant: {}, expiration date: {})",
                        key.getKeyId(), tenant, key.getValidTo());

                sendNotification(tenant, key);
                key.setExpiryNotifiedValidTo(key.getValidTo());
                kmsKeyRepository.save(key);
                notifiedCount++;

            } catch (Exception e) {
                log.error("Failed to send expiry notification for key: {} (tenant: {})", key.getKeyId(), tenant, e);
                errorCount++;
            }
        }

        if (notifiedCount > 0 || errorCount > 0) {
            log.info("Tenant {}: notified={}, errors={}", tenant, notifiedCount, errorCount);
        }
        return new NotificationResult(notifiedCount, errorCount);
    }

    /**
     * Records the expiry warning in the audit trail and logs it. E-mail delivery to the tenant
     * administrators is not wired yet (no recipient/template available in the service).
     */
    private void sendNotification(String tenant, KmsKey key) {
        log.warn("KMS key {} of tenant {} expires on {}", key.getKeyId(), tenant, key.getValidTo());
        try {
            auditService.logAction(tenant, IKmsActionType.Types.KEY_EXPIRY_WARNING, key.getKeyId(), "SYSTEM", null,
                    "SUCCESS", "Key material expires on " + key.getValidTo(), null);
        } catch (Exception e) {
            log.warn("Failed to audit the expiry warning of key {} (tenant: {}): {}", key.getKeyId(), tenant, e.getMessage());
        }
    }

    // Helper class to hold notification results
    private static class NotificationResult {
        final int notifiedCount;
        final int errorCount;

        NotificationResult(int notifiedCount, int errorCount) {
            this.notifiedCount = notifiedCount;
            this.errorCount = errorCount;
        }
    }
}