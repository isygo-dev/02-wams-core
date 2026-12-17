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

    /**
     * E-mail recipients of the expiry warnings (comma separated), for every tenant without its own list. Empty (default)
     * = no e-mail, the warning is only logged and audited. A tenant can have its own list in
     * app.kms.key-expiry.notification.tenants.<tenant>.
     */
    @Value("${app.kms.key-expiry.notification.recipients:}")
    private String defaultRecipients = "";

    @Autowired
    private org.springframework.core.env.Environment environment;

    @Autowired
    private eu.isygoit.service.IMsgService msgService;

    @Autowired
    private eu.isygoit.config.AppProperties appProperties;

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

    private static final String EMAIL_SUBJECT = "KMS key expiring soon";

    /**
     * Recipients of the tenant: its own list, otherwise the default one.
     */
    private List<String> recipientsOf(String tenant) {
        String own = environment.getProperty("app.kms.key-expiry.notification.tenants." + tenant);
        String raw = (own != null && !own.isBlank()) ? own : defaultRecipients;
        List<String> recipients = new java.util.ArrayList<>();
        if (raw != null) {
            for (String address : raw.split(",")) {
                if (!address.isBlank()) {
                    recipients.add(address.trim());
                }
            }
        }
        return recipients;
    }

    /**
     * Sends the warning to the recipients of the tenant (nothing when none is configured). A delivery failure is
     * thrown so that the key is not marked as notified and is retried by the next run.
     */
    private void sendEmails(String tenant, KmsKey key) {
        List<String> recipients = recipientsOf(tenant);
        if (recipients.isEmpty()) {
            return;
        }
        String content = "The key material of the KMS key " + key.getKeyId() + " (tenant " + tenant
                + ") expires on " + key.getValidTo() + ". Import new key material or replace the key before that date.";
        for (String address : recipients) {
            try {
                eu.isygoit.dto.data.MailMessageDto message = eu.isygoit.dto.data.MailMessageDto.builder()
                        .subject(EMAIL_SUBJECT)
                        .senderTenant(tenant)
                        .toAddr(address)
                        .fromAddr("noreply@" + tenant + ".com")
                        .templateName(eu.isygoit.enums.IEnumEmailTemplate.Types.MESSAGE_TEMPLATE)
                        .variables(eu.isygoit.dto.data.MailMessageDto.getVariablesAsString(java.util.Map.of(
                                eu.isygoit.types.MsgTemplateVariables.V_TENANT_NAME, tenant,
                                eu.isygoit.types.MsgTemplateVariables.V_MESSAGE_CONTENT, content)))
                        .build();
                msgService.sendMessage(tenant, message, appProperties.isSendAsyncEmail());
            } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
                throw new IllegalStateException("Cannot build the expiry e-mail of key " + key.getKeyId(), e);
            }
        }
    }

    /**
     * Sends the e-mail warning (when recipients are configured), logs it and records it in the audit trail.
     */
    private void sendNotification(String tenant, KmsKey key) {
        log.warn("KMS key {} of tenant {} expires on {}", key.getKeyId(), tenant, key.getValidTo());
        sendEmails(tenant, key);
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