package eu.isygoit.service.impl;

import eu.isygoit.enums.IKmsActionType;
import eu.isygoit.model.KmsKeyUsage;
import eu.isygoit.repository.KmsAuditLogRepository;
import eu.isygoit.repository.KmsKeyUsageRepository;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Per-key usage counters (US-KMS-029). Operations are accumulated in memory and written in batches
 * (app.kms.usage-counters.flush-seconds); nothing happens unless app.kms.usage-counters.enabled=true. A key seen for
 * the first time is initialised from the audit rows (once), so the history is not lost.
 */
@Slf4j
@Service
public class KeyUsageCounterService {

    @Value("${app.kms.usage-counters.enabled:false}")
    private boolean enabled = false;

    @Value("${app.kms.usage-counters.flush-seconds:10}")
    private int flushSeconds = 10;

    @Autowired
    private KmsKeyUsageRepository usageRepository;

    @Autowired
    private KmsAuditLogRepository auditLogRepository;

    private static final class Pending {
        final String tenant;
        final String keyId;
        final AtomicLong encrypt = new AtomicLong();
        final AtomicLong decrypt = new AtomicLong();

        Pending(String tenant, String keyId) {
            this.tenant = tenant;
            this.keyId = keyId;
        }
    }

    private final Map<String, Pending> pending = new ConcurrentHashMap<>();
    private ScheduledExecutorService executor;

    public boolean isEnabled() {
        return enabled;
    }

    @PostConstruct
    void start() {
        if (!enabled) {
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "kms-usage-counters");
            t.setDaemon(true);
            return t;
        });
        executor.scheduleWithFixedDelay(this::flush, flushSeconds, flushSeconds, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stop() {
        if (executor != null) {
            executor.shutdown();
            flush();
        }
    }

    /**
     * Counts one successful operation (only ENCRYPT and DECRYPT are counted).
     */
    public void record(String tenant, String keyId, IKmsActionType.Types action) {
        if (!enabled || tenant == null || keyId == null) {
            return;
        }
        if (action != IKmsActionType.Types.ENCRYPT && action != IKmsActionType.Types.DECRYPT) {
            return;
        }
        Pending p = pending.computeIfAbsent(tenant + "|" + keyId, k -> new Pending(tenant, keyId));
        (action == IKmsActionType.Types.ENCRYPT ? p.encrypt : p.decrypt).incrementAndGet();
    }

    synchronized void flush() {
        for (String id : new ArrayList<>(pending.keySet())) {
            Pending p = pending.remove(id);
            if (p == null) {
                continue;
            }
            long enc = p.encrypt.get();
            long dec = p.decrypt.get();
            try {
                if (usageRepository.findByTenantAndKeyId(p.tenant, p.keyId).isPresent()) {
                    usageRepository.increment(p.tenant, p.keyId, enc, dec, LocalDateTime.now());
                } else {
                    // First time: the audit rows already contain these operations, so start from them
                    var stats = auditLogRepository.getUsageStatsByTenantAndKeyId(p.tenant, p.keyId,
                            IKmsActionType.Types.ENCRYPT, IKmsActionType.Types.DECRYPT);
                    usageRepository.save(KmsKeyUsage.builder()
                            .tenant(p.tenant)
                            .keyId(p.keyId)
                            .encryptCount(stats != null && stats.getEncryptCount() != null ? stats.getEncryptCount() : enc)
                            .decryptCount(stats != null && stats.getDecryptCount() != null ? stats.getDecryptCount() : dec)
                            .lastUsedDate(LocalDateTime.now())
                            .build());
                }
            } catch (Exception e) {
                log.warn("Usage counters of key {} not written: {}", p.keyId, e.getMessage());
            }
        }
    }
}
