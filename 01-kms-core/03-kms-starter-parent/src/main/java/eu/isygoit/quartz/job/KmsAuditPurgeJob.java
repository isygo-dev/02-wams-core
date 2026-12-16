package eu.isygoit.quartz.job;

import eu.isygoit.config.AppProperties;
import eu.isygoit.quartz.service.AbstractQuartzJob;
import eu.isygoit.quartz.service.KmsAuditPurgeService;
import eu.isygoit.quartz.service.QuartzService;
import eu.isygoit.quartz.types.SingleJobData;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.quartz.CronScheduleBuilder;
import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobDetail;
import org.quartz.Trigger;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.stereotype.Service;

import java.util.Date;

/**
 * Quartz job that purges the audit rows older than the configured retention (no-op while the retention is 0).
 */
@Slf4j
@Service
@DisallowConcurrentExecution
public class KmsAuditPurgeJob extends AbstractQuartzJob {

    public static final String groupName = "um_default";
    public static final String triggerName = "kms_audit_purge_job_trigger";

    private final AppProperties appProperties;

    @Getter
    @Autowired
    private KmsAuditPurgeService jobService;

    public KmsAuditPurgeJob(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    @Bean(name = "kmsAuditPurgeJobDetail")
    public JobDetail kmsAuditPurgeJobDetail(@Autowired QuartzService quartzService) {
        return quartzService.createJobDetail(KmsAuditPurgeJob.class,
                "kmsAuditPurgeJobDetail",
                groupName,
                new SingleJobData("name", "audit-purge"));
    }

    @Bean
    public Trigger kmsAuditPurgeJobTrigger(@Autowired QuartzService quartzService,
                                           @Autowired @Qualifier("kmsAuditPurgeJobDetail") JobDetail kmsAuditPurgeJobDetail) {
        CronScheduleBuilder scheduleBuilder = CronScheduleBuilder.cronSchedule(appProperties.getKmsAuditPurgeCron());

        return quartzService.createJobTrigger(
                kmsAuditPurgeJobDetail,
                triggerName,
                KmsAuditPurgeJob.groupName,
                scheduleBuilder,
                new Date()
        );
    }
}
