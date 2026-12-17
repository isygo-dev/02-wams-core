package eu.isygoit.config;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * The type App properties.
 * <p>
 * Registered as a bean through {@code @EnableConfigurationProperties} (AppConfig) / {@code @ConfigurationPropertiesScan}
 * exactly like the pilot (no additional {@code @Component}, which would create a second bean of the same type).
 */
@Data
@ConfigurationProperties(prefix = "app")
public class AppProperties extends ComAppProperties {

    // Same properties as the pilot, with defaults so the plan service starts without the identity-only keys.
    @Value("${app.jwt.deactivateOldTokens:false}")
    private boolean deactivateOldTokens;

    @Value("${app.quartz.password.check-period-day:1}")
    private Integer pwdExpiredCheckPeriodDay;

    @Value("${app.quartz.password.less-remaining-days:7}")
    private Integer pwdExpiredLessRemainigDays;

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
