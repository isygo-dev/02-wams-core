package eu.isygoit.config;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The type App properties.
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties extends ComAppProperties {

    @Value("${app.jwt.deactivateOldTokens}")
    private boolean deactivateOldTokens;

    @Value("${app.quartz.password.check-period-day}")
    private Integer pwdExpiredCheckPeriodDay;

    @Value("${app.quartz.password.less-remaining-days}")
    private Integer pwdExpiredLessRemainigDays;

    /**
     * Cron (Quartz syntax) of the automatic key deletion job. Default: every day at 00:00.
     */
    @Value("${app.quartz.kms.deletion-cron:0 0 0 * * ?}")
    private String kmsDeletionCron = "0 0 0 * * ?";

    /**
     * Cron (Quartz syntax) of the key expiry notification job. Default: every day at 01:00.
     */
    @Value("${app.quartz.kms.expiry-cron:0 0 1 * * ?}")
    private String kmsExpiryCron = "0 0 1 * * ?";

    /**
     * Cron (Quartz syntax) of the automatic key rotation job. Default: every day at 02:00.
     */
    @Value("${app.quartz.kms.rotation-cron:0 0 2 * * ?}")
    private String kmsRotationCron = "0 0 2 * * ?";

    /**
     * Audit rows older than this many days are purged by the retention job. 0 (default) keeps everything.
     */
    @Value("${app.kms.audit.retention-days:0}")
    private int kmsAuditRetentionDays = 0;

    /**
     * Number of audit rows deleted per batch by the retention job.
     */
    @Value("${app.kms.audit.purge-batch-size:1000}")
    private int kmsAuditPurgeBatchSize = 1000;

    /**
     * Cron (Quartz syntax) of the audit retention job. Default: every day at 03:30.
     */
    @Value("${app.quartz.kms.audit-purge-cron:0 30 3 * * ?}")
    private String kmsAuditPurgeCron = "0 30 3 * * ?";

    @Value("${app.kms.cache.expiry-minutes:30}")
    private Long kmsCacheExpiryMinutes = 30L;

    @Value("${app.kms.cache.maximum-size:10000}")
    private Long kmsCacheMaximumSize = 10_000L;

    /**
     * When true, the Spring Security chain only permits public routes, API-docs (if exposed) and internally signed
     * calls, and requires authentication for everything else. Default false keeps the legacy behavior
     * (every route permitted by Spring Security; authentication is then enforced by the JWT filter only).
     */
    /**
     * When true, the application refuses to start if a security-critical setting is missing or still has its
     * well-known default value (internal HMAC key, JWT secret). Default false only logs warnings.
     */
    @Value("${app.security.fail-fast:false}")
    private boolean securityFailFast;

    @Value("${app.security.strict-perimeter:false}")
    private boolean securityStrictPerimeter;

    /**
     * Swagger / OpenAPI routes are left open only when this is true (used in strict perimeter mode only).
     */
    @Value("${app.security.expose-api-docs:false}")
    private boolean securityExposeApiDocs;

    /**
     * Comma separated list of allowed CORS origins. Default "*" keeps the legacy behavior.
     */
    @Value("${app.cors.allowed-origins:*}")
    private String corsAllowedOrigins = "*";

    @Value("${app.cors.allowed-methods:*}")
    private String corsAllowedMethods = "*";

    @Value("${app.cors.allowed-headers:*}")
    private String corsAllowedHeaders = "*";

    /**
     * Comma separated list of extra routes open to everyone in strict perimeter mode (health probes...).
     */
    @Value("${app.security.public-paths:}")
    private String securityPublicPaths = "";
}
