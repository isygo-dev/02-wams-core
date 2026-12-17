package eu.isygoit.config;

import lombok.Data;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * The type App properties.
 */
@Data
@Component
@ConfigurationProperties(prefix = "app")
public class AppProperties extends ComAppProperties {

    @Value("${spring.mail.host}")
    private String mailHost;
    @Value("${spring.mail.port}")
    private Integer mailPort;
    @Value("${spring.mail.debug}")
    private String mailDebug;
    @Value("${spring.mail.default-sender}")
    private String defaultSender;
    @Value("${spring.mail.username}")
    private String mailUserName;
    @Value("${spring.mail.password}")
    private String mailPassword;
    @Value("${spring.mail.properties.mail.smtp.auth}")
    private String mailSmtpAuth;
    @Value("${spring.mail.transport.protocol}")
    private String mailProtocol;
    @Value("${spring.mail.properties.mail.smtp.connectiontimeout}")
    private String mailSmtpConTimeout;
    @Value("${spring.mail.properties.mail.smtp.timeout}")
    private String mailSmtpTimeout;
    @Value("${spring.mail.properties.mail.smtp.writetimeout}")
    private String mailSmtpWriteTimeout;
    @Value("${spring.mail.properties.mail.smtp.starttls.enable}")
    private String mailSmtpStarttls;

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
