package eu.isygoit.quartz.service;

import eu.isygoit.config.AppProperties;
import eu.isygoit.repository.KmsAuditLogRepository;
import lombok.extern.slf4j.Slf4j;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Deletes audit rows older than {@code app.kms.audit.retention-days}, in bounded batches so that the
 * table never grows without limit and no single transaction becomes huge.
 * Disabled (nothing is deleted) while the retention is 0, which is the default.
 */
@Slf4j
@Service
public class KmsAuditPurgeService extends AbstractJobService {

    /**
     * Safety bound on the number of batches of one run (the remainder is purged by the next run).
     */
    private static final int MAX_BATCHES_PER_RUN = 1000;

    @Autowired
    private KmsAuditLogRepository kmsAuditLogRepository;

    @Autowired
    private AppProperties appProperties;

    @Override
    public void performJob(JobExecutionContext jobExecutionContext) {
        int retentionDays = appProperties.getKmsAuditRetentionDays();
        if (retentionDays <= 0) {
            log.debug("Audit retention disabled, nothing to purge");
            return;
        }
        int batchSize = Math.max(appProperties.getKmsAuditPurgeBatchSize(), 1);
        LocalDateTime before = LocalDateTime.now().minusDays(retentionDays);

        long deleted = 0;
        for (int batch = 0; batch < MAX_BATCHES_PER_RUN; batch++) {
            List<Long> ids = kmsAuditLogRepository.findIdsOlderThan(before, PageRequest.of(0, batchSize));
            if (ids.isEmpty()) {
                break;
            }
            kmsAuditLogRepository.deleteAllByIdInBatch(ids);
            deleted += ids.size();
            if (ids.size() < batchSize) {
                break;
            }
        }
        log.info("Audit retention purge completed: {} rows older than {} deleted", deleted, before);
    }
}
